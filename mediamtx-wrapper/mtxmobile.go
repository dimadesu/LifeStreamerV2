// Package mtxmobile provides a minimal embedded MediaMTX server (RTMP + SRT only)
// designed for Android integration via gomobile.
//
// It intentionally avoids importing WebRTC, HLS, MoQ, RTSP, Playback, Metrics,
// PPROF, HTTP API, or self-upgrade packages so the Go linker dead-code eliminates
// unused protocol stacks and no `go generate` assets are required.
package mtxmobile

import (
	"context"
	"fmt"
	"sync"
	"sync/atomic"
	"time"

	"github.com/bluenviron/mediamtx/internal/auth"
	"github.com/bluenviron/mediamtx/internal/conf"
	"github.com/bluenviron/mediamtx/internal/defs"
	"github.com/bluenviron/mediamtx/internal/externalcmd"
	"github.com/bluenviron/mediamtx/internal/logger"
	"github.com/bluenviron/mediamtx/internal/servers/rtmp"
	"github.com/bluenviron/mediamtx/internal/servers/srt"
	"github.com/bluenviron/mediamtx/internal/stream"
)

const (
	defaultReadTimeout       = 10 * conf.Duration(time.Second)
	defaultWriteTimeout      = 10 * conf.Duration(time.Second)
	defaultWriteQueueSize    = 512
	defaultUDPMaxPayloadSize = 1452
	defaultSRTMinLatency     = 120 * conf.Duration(time.Millisecond)
)

// slimPath implements defs.Path for an active stream path.
type slimPath struct {
	name      string
	pathConf  *conf.Path
	publisher defs.Publisher
	stream    *stream.Stream
	readers   map[defs.Reader]struct{}
}

func (p *slimPath) Name() string {
	return p.name
}

func (p *slimPath) SafeConf() *conf.Path {
	return p.pathConf
}

func (p *slimPath) ExternalCmdEnv() externalcmd.Environment {
	return externalcmd.Environment{
		"MTX_PATH": p.name,
	}
}

func (p *slimPath) RemovePublisher(req defs.PathRemovePublisherReq) {
	globalServer.removePublisher(p.name, req.Author)
}

func (p *slimPath) RemoveReader(req defs.PathRemoveReaderReq) {
	globalServer.removeReader(p.name, req.Author)
}

// StatusListener receives asynchronous server status notifications.
// It is implemented on the Android (Java/Kotlin) side through gomobile.
type StatusListener interface {
	// OnFatalError is called after a listener (RTMP or SRT) fails unrecoverably
	// and the embedded server has been shut down as a consequence.
	OnFatalError(message string)
}

// slimServer coordinates the embedded RTMP and SRT servers and their active paths.
type slimServer struct {
	mu              sync.Mutex
	running         bool
	generation      uint64
	listener        StatusListener
	logger          atomic.Pointer[logger.Logger]
	externalCmdPool *externalcmd.Pool
	defaultPathConf *conf.Path
	paths           map[string]*slimPath
	rtmpServer      *rtmp.Server
	srtServer       *srt.Server
}

var globalServer = &slimServer{}

// Log implements logger.Writer.
func (s *slimServer) Log(level logger.Level, format string, args ...any) {
	if l := s.logger.Load(); l != nil {
		l.Log(level, format, args...)
	}
}

// OnFatalError is called by rtmp.Server or srt.Server on unrecoverable listener error.
//
// It is invoked from inside the failing server's run goroutine, which Close() waits on,
// so the shutdown must happen asynchronously to avoid a self-deadlock.
func (s *slimServer) OnFatalError(ctx context.Context, err error) {
	// The failing server is already being closed (e.g. by Stop()): nothing to do.
	if ctx.Err() != nil {
		return
	}

	s.mu.Lock()
	running := s.running
	gen := s.generation
	s.mu.Unlock()

	if !running {
		return
	}

	s.Log(logger.Error, "fatal server error: %v", err)
	go s.handleFatalError(gen, err)
}

// handleFatalError shuts down the server instance identified by gen (unless it has
// already been stopped or replaced) and notifies the registered StatusListener.
func (s *slimServer) handleFatalError(gen uint64, err error) {
	s.mu.Lock()
	if !s.running || s.generation != gen {
		s.mu.Unlock()
		return
	}
	listener := s.listener
	s.cleanupLocked()
	s.mu.Unlock()

	if listener != nil {
		listener.OnFatalError(err.Error())
	}
}

func (s *slimServer) setListener(l StatusListener) {
	s.mu.Lock()
	defer s.mu.Unlock()
	s.listener = l
}

// FindPathConf implements rtmp/srt serverPathManager.
func (s *slimServer) FindPathConf(req defs.PathFindPathConfReq) (*defs.PathFindPathConfRes, error) {
	s.mu.Lock()
	defer s.mu.Unlock()

	if !s.running {
		return nil, fmt.Errorf("server is not running")
	}

	return &defs.PathFindPathConfRes{
		Conf: s.defaultPathConf,
		AuthRes: &auth.Result{
			User: req.AccessRequest.Credentials.User,
		},
	}, nil
}

// AddPublisher implements rtmp/srt serverPathManager.
//
// Paths use "override publisher" semantics: the newest publisher always wins and any
// existing publisher (plus its readers and stream) is closed. The swap happens in a
// single critical section so concurrent publishers to the same path can never leave
// an orphaned publisher or stream behind.
func (s *slimServer) AddPublisher(req defs.PathAddPublisherReq) (*defs.PathAddPublisherRes, error) {
	if !s.isRunning() {
		return nil, fmt.Errorf("server is not running")
	}

	pathName := req.AccessRequest.Name

	strm := &stream.Stream{
		OrigDesc:          req.Desc,
		AlwaysAvailable:   false,
		WriteQueueSize:    defaultWriteQueueSize,
		UDPMaxPayloadSize: defaultUDPMaxPayloadSize,
		RTSPEncryption:    conf.EncryptionNo,
		ReplaceNTP:        req.ReplaceNTP,
		Parent:            s,
	}
	if err := strm.Initialize(); err != nil {
		return nil, err
	}

	subStream := &stream.SubStream{
		Stream:        strm,
		UseRTPPackets: req.UseRTPPackets,
	}
	if err := subStream.Initialize(); err != nil {
		strm.Close()
		return nil, err
	}

	s.mu.Lock()
	if !s.running {
		s.mu.Unlock()
		strm.Close()
		return nil, fmt.Errorf("server is stopping")
	}

	pa := &slimPath{
		name:      pathName,
		pathConf:  s.defaultPathConf,
		publisher: req.Author,
		stream:    strm,
		readers:   make(map[defs.Reader]struct{}),
	}
	prev := s.paths[pathName]
	s.paths[pathName] = pa
	s.mu.Unlock()

	// Close the displaced publisher/readers outside the lock to prevent deadlock
	// when their Close() methods call RemovePublisher / RemoveReader. Those calls
	// are no-ops because the path entry now belongs to the new publisher.
	if prev != nil {
		s.Log(logger.Info, "[path %s] closing existing publisher", pathName)
		closePath(prev)
	}

	req.Author.Log(logger.Info, "is publishing to path '%s', %s",
		pathName, defs.MediasInfo(req.Desc.Medias))

	return &defs.PathAddPublisherRes{
		Path:      pa,
		AuthRes:   &auth.Result{},
		SubStream: subStream,
	}, nil
}

// closePath closes a path's publisher, readers and stream. It must be called without
// holding s.mu, after the path has been removed from (or replaced in) s.paths.
// Once detached, pa.readers is no longer mutated: AddReader and removeReader only
// operate on paths that are still present in s.paths.
func closePath(pa *slimPath) {
	if pa.publisher != nil {
		pa.publisher.Close()
	}
	for r := range pa.readers {
		r.Close()
	}
	if pa.stream != nil {
		pa.stream.Close()
	}
}

// AddReader implements rtmp/srt serverPathManager.
func (s *slimServer) AddReader(req defs.PathAddReaderReq) (*defs.PathAddReaderRes, error) {
	s.mu.Lock()
	defer s.mu.Unlock()

	if !s.running {
		return nil, fmt.Errorf("server is not running")
	}

	pathName := req.AccessRequest.Name
	pa, ok := s.paths[pathName]
	if !ok || pa.stream == nil {
		return nil, &defs.PathNoStreamAvailableError{PathName: pathName}
	}

	pa.readers[req.Author] = struct{}{}

	return &defs.PathAddReaderRes{
		Path:    pa,
		AuthRes: &auth.Result{},
		Stream:  pa.stream,
	}, nil
}

func (s *slimServer) removePublisher(pathName string, author defs.Publisher) {
	s.mu.Lock()
	pa, ok := s.paths[pathName]
	if !ok || pa.publisher != author {
		s.mu.Unlock()
		return
	}

	var readers []defs.Reader
	for r := range pa.readers {
		readers = append(readers, r)
	}
	strm := pa.stream
	delete(s.paths, pathName)
	s.mu.Unlock()

	for _, r := range readers {
		r.Close()
	}
	if strm != nil {
		strm.Close()
	}
	s.Log(logger.Info, "[path %s] publisher disconnected", pathName)
}

func (s *slimServer) removeReader(pathName string, author defs.Reader) {
	s.mu.Lock()
	defer s.mu.Unlock()

	if pa, ok := s.paths[pathName]; ok {
		delete(pa.readers, author)
	}
}

func (s *slimServer) start(rtmpPort int, srtPort int) error {
	s.mu.Lock()
	defer s.mu.Unlock()

	if s.running {
		return nil
	}

	if rtmpPort <= 0 && srtPort <= 0 {
		return fmt.Errorf("at least one of rtmpPort or srtPort must be > 0")
	}

	l := &logger.Logger{
		Level:        logger.Info,
		Destinations: []logger.Destination{logger.DestinationStdout},
	}
	if err := l.Initialize(); err != nil {
		return err
	}

	cmdPool := &externalcmd.Pool{}
	cmdPool.Initialize()

	s.logger.Store(l)
	s.externalCmdPool = cmdPool
	s.defaultPathConf = &conf.Path{
		Source:            "publisher",
		OverridePublisher: true,
	}
	s.paths = make(map[string]*slimPath)
	s.running = true
	s.generation++

	if rtmpPort > 0 {
		rtmpSrv := &rtmp.Server{
			Address:         fmt.Sprintf(":%d", rtmpPort),
			ReadTimeout:     defaultReadTimeout,
			WriteTimeout:    defaultWriteTimeout,
			Encryption:      false,
			ExternalCmdPool: cmdPool,
			PathManager:     s,
			Parent:          s,
		}
		if err := rtmpSrv.Initialize(); err != nil {
			s.cleanupLocked()
			return fmt.Errorf("RTMP server init failed on port %d: %w", rtmpPort, err)
		}
		s.rtmpServer = rtmpSrv
	}

	if srtPort > 0 {
		srtSrv := &srt.Server{
			Address:           fmt.Sprintf(":%d", srtPort),
			MinLatency:        defaultSRTMinLatency,
			ReadTimeout:       defaultReadTimeout,
			WriteTimeout:      defaultWriteTimeout,
			UDPMaxPayloadSize: defaultUDPMaxPayloadSize,
			ExternalCmdPool:   cmdPool,
			PathManager:       s,
			Parent:            s,
		}
		if err := srtSrv.Initialize(); err != nil {
			s.cleanupLocked()
			return fmt.Errorf("SRT server init failed on port %d: %w", srtPort, err)
		}
		s.srtServer = srtSrv
	}

	return nil
}

func (s *slimServer) cleanupLocked() {
	s.running = false
	srtSrv := s.srtServer
	rtmpSrv := s.rtmpServer
	paths := s.paths
	cmdPool := s.externalCmdPool
	l := s.logger.Swap(nil)

	s.srtServer = nil
	s.rtmpServer = nil
	s.paths = nil
	s.externalCmdPool = nil

	// Release lock while closing servers so active connection goroutines can call
	// RemovePublisher / RemoveReader without deadlocking on s.mu.
	s.mu.Unlock()

	if srtSrv != nil {
		srtSrv.Close()
	}
	if rtmpSrv != nil {
		rtmpSrv.Close()
	}
	for _, pa := range paths {
		for r := range pa.readers {
			r.Close()
		}
		if pa.publisher != nil {
			pa.publisher.Close()
		}
		if pa.stream != nil {
			pa.stream.Close()
		}
	}
	if cmdPool != nil {
		cmdPool.Close()
	}
	if l != nil {
		l.Close()
	}

	s.mu.Lock()
}

func (s *slimServer) stop() {
	s.mu.Lock()
	defer s.mu.Unlock()

	if !s.running {
		return
	}
	s.cleanupLocked()
}

func (s *slimServer) isRunning() bool {
	s.mu.Lock()
	defer s.mu.Unlock()
	return s.running
}

// Start launches the embedded MediaMTX RTMP and SRT servers on the given ports.
// Pass rtmpPort=1935 and srtPort=8890 for standard MediaMTX ports.
// If the server is already running, Start is a no-op and returns nil.
func Start(rtmpPort int, srtPort int) error {
	return globalServer.start(rtmpPort, srtPort)
}

// Stop shuts down the embedded MediaMTX RTMP and SRT servers and disconnects all clients.
func Stop() {
	globalServer.stop()
}

// IsRunning returns true when the embedded MediaMTX server is active.
func IsRunning() bool {
	return globalServer.isRunning()
}

// SetStatusListener registers a listener notified when the server stops because of
// a fatal error. Pass nil to unregister.
func SetStatusListener(l StatusListener) {
	globalServer.setListener(l)
}
