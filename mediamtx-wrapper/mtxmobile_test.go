package mtxmobile

import (
	"context"
	"fmt"
	"net"
	"net/url"
	"sync"
	"sync/atomic"
	"testing"
	"time"

	"github.com/bluenviron/gortmplib"
	"github.com/bluenviron/gortmplib/pkg/codecs"
	"github.com/bluenviron/gortsplib/v5/pkg/description"
	"github.com/bluenviron/gortsplib/v5/pkg/format"
	"github.com/bluenviron/mediacommon/v2/pkg/codecs/mpeg4audio"
	"github.com/bluenviron/mediamtx/internal/defs"
	"github.com/bluenviron/mediamtx/internal/logger"
	srt "github.com/datarhei/gosrt"
)

func getFreeTCPPort(t *testing.T) int {
	t.Helper()
	ln, err := net.Listen("tcp", "127.0.0.1:0")
	if err != nil {
		t.Fatalf("failed to find free TCP port: %v", err)
	}
	port := ln.Addr().(*net.TCPAddr).Port
	ln.Close()
	return port
}

func getFreeUDPPort(t *testing.T) int {
	t.Helper()
	ln, err := net.ListenPacket("udp", "127.0.0.1:0")
	if err != nil {
		t.Fatalf("failed to find free UDP port: %v", err)
	}
	port := ln.LocalAddr().(*net.UDPAddr).Port
	ln.Close()
	return port
}

func TestStartStopAndPublishRead(t *testing.T) {
	defer Stop()

	if IsRunning() {
		t.Fatal("expected IsRunning() to be false before Start()")
	}

	rtmpPort := getFreeTCPPort(t)
	srtPort := getFreeUDPPort(t)

	if err := Start(rtmpPort, srtPort); err != nil {
		t.Fatalf("Start(%d, %d) failed: %v", rtmpPort, srtPort, err)
	}
	if !IsRunning() {
		t.Fatal("expected IsRunning() to be true after Start()")
	}

	// Starting again while running should be a no-op
	if err := Start(rtmpPort, srtPort); err != nil {
		t.Fatalf("idempotent Start failed: %v", err)
	}

	// 1. Publish a test RTMP stream to rtmp://127.0.0.1:<rtmpPort>/publish/live
	u, err := url.Parse(fmt.Sprintf("rtmp://127.0.0.1:%d/publish/live", rtmpPort))
	if err != nil {
		t.Fatalf("url.Parse: %v", err)
	}

	pubConn := &gortmplib.Client{
		URL:     u,
		Publish: true,
	}
	if err := pubConn.Initialize(context.Background()); err != nil {
		t.Fatalf("pubConn.Initialize failed: %v", err)
	}
	defer pubConn.Close()

	videoTrack := &gortmplib.Track{
		Codec: &codecs.H264{
			SPS: []byte{0x67, 0x42, 0xc0, 0x28, 0xd9, 0x00, 0x78, 0x02, 0x27, 0xe5, 0x84, 0x00, 0x00, 0x03, 0x00, 0x04, 0x00, 0x00, 0x03, 0x00, 0xf0, 0x3c, 0x60, 0xc9, 0x20},
			PPS: []byte{0x68, 0xcb, 0x83, 0xcb, 0x20},
		},
	}
	audioTrack := &gortmplib.Track{
		Codec: &codecs.MPEG4Audio{
			Config: &mpeg4audio.AudioSpecificConfig{
				Type:         mpeg4audio.ObjectTypeAACLC,
				SampleRate:   48000,
				ChannelCount: 2,
			},
		},
	}

	w := &gortmplib.Writer{
		Conn:   pubConn,
		Tracks: []*gortmplib.Track{videoTrack, audioTrack},
	}
	if err := w.Initialize(); err != nil {
		t.Fatalf("gortmplib.Writer.Initialize failed: %v", err)
	}

	// Write frames at 1s and 2s PTS so gortmplib.Reader.Initialize() on the server
	// completes its track probes and registers the publisher on path "publish/live".
	err = w.WriteH264(videoTrack, 1*time.Second, 1*time.Second, [][]byte{
		{0x05, 0x01, 0x02, 0x03},
	})
	if err != nil {
		t.Fatalf("WriteH264 failed: %v", err)
	}
	err = w.WriteMPEG4Audio(audioTrack, 1*time.Second, []byte{0x01, 0x02, 0x03, 0x04})
	if err != nil {
		t.Fatalf("WriteMPEG4Audio failed: %v", err)
	}
	err = w.WriteH264(videoTrack, 2*time.Second, 2*time.Second, [][]byte{
		{0x05, 0x01, 0x02, 0x03},
	})
	if err != nil {
		t.Fatalf("second WriteH264 failed: %v", err)
	}

	// Give server a moment to process publisher initialization
	time.Sleep(150 * time.Millisecond)

	// 2. Connect an SRT reader to srt://127.0.0.1:<srtPort>?streamid=read:publish/live
	srtConf := srt.DefaultConfig()
	srtURL := fmt.Sprintf("srt://127.0.0.1:%d?streamid=read:publish/live", srtPort)
	srtAddr, err := srtConf.UnmarshalURL(srtURL)
	if err != nil {
		t.Fatalf("srtConf.UnmarshalURL(%s) failed: %v", srtURL, err)
	}
	if err := srtConf.Validate(); err != nil {
		t.Fatalf("srtConf.Validate failed: %v", err)
	}
	srtConn, err := srt.Dial("srt", srtAddr, srtConf)
	if err != nil {
		t.Fatalf("srt.Dial to %s failed: %v", srtAddr, err)
	}
	defer srtConn.Close()

	// 3. Connect an RTMP reader to rtmp://127.0.0.1:<rtmpPort>/publish/live
	// Note: Start reader.Initialize() in a goroutine while the publisher sends a frame,
	// because MediaMTX's RTMP reader waits for track headers/first data during handshake.
	readConn := &gortmplib.Client{
		URL:     u,
		Publish: false,
	}
	readDone := make(chan error, 1)
	go func() {
		readDone <- readConn.Initialize(context.Background())
	}()

	time.Sleep(50 * time.Millisecond)
	_ = w.WriteH264(videoTrack, 33*time.Millisecond, 33*time.Millisecond, [][]byte{
		{0x65, 0x88, 0x84, 0x00, 0x10},
	})

	if err := <-readDone; err != nil {
		t.Fatalf("readConn.Initialize failed: %v", err)
	}
	defer readConn.Close()

	// Close client connections before stopping server
	pubConn.Close()
	readConn.Close()
	srtConn.Close()

	// Stop the server and ensure clean teardown
	Stop()
	if IsRunning() {
		t.Fatal("expected IsRunning() to be false after Stop()")
	}
}

type testStatusListener struct {
	errs chan string
}

func (l *testStatusListener) OnFatalError(message string) {
	l.errs <- message
}

func TestFatalErrorStopsServerAndNotifiesListener(t *testing.T) {
	defer Stop()

	listener := &testStatusListener{errs: make(chan string, 1)}
	SetStatusListener(listener)
	defer SetStatusListener(nil)

	if err := Start(getFreeTCPPort(t), getFreeUDPPort(t)); err != nil {
		t.Fatalf("Start failed: %v", err)
	}

	globalServer.OnFatalError(context.Background(), fmt.Errorf("listener exploded"))

	select {
	case msg := <-listener.errs:
		if msg != "listener exploded" {
			t.Fatalf("unexpected fatal error message: %q", msg)
		}
	case <-time.After(5 * time.Second):
		t.Fatal("StatusListener.OnFatalError was not called")
	}

	if IsRunning() {
		t.Fatal("expected IsRunning() to be false after a fatal error")
	}

	// The server must be restartable after a fatal error.
	if err := Start(getFreeTCPPort(t), getFreeUDPPort(t)); err != nil {
		t.Fatalf("restart after fatal error failed: %v", err)
	}
	if !IsRunning() {
		t.Fatal("expected IsRunning() to be true after restart")
	}
}

func TestFatalErrorIgnoredForCancelledOrStaleServer(t *testing.T) {
	defer Stop()

	listener := &testStatusListener{errs: make(chan string, 2)}
	SetStatusListener(listener)
	defer SetStatusListener(nil)

	if err := Start(getFreeTCPPort(t), getFreeUDPPort(t)); err != nil {
		t.Fatalf("Start failed: %v", err)
	}

	// Errors reported by a server that is already being closed are ignored.
	ctx, cancel := context.WithCancel(context.Background())
	cancel()
	globalServer.OnFatalError(ctx, fmt.Errorf("closing"))

	// Errors belonging to a previous server generation are ignored.
	globalServer.mu.Lock()
	staleGen := globalServer.generation - 1
	globalServer.mu.Unlock()
	globalServer.handleFatalError(staleGen, fmt.Errorf("stale"))

	select {
	case msg := <-listener.errs:
		t.Fatalf("unexpected fatal error notification: %q", msg)
	case <-time.After(200 * time.Millisecond):
	}

	if !IsRunning() {
		t.Fatal("expected server to keep running")
	}
}

type fakePublisher struct {
	closed atomic.Int32
}

func (p *fakePublisher) Log(logger.Level, string, ...any) {}

func (p *fakePublisher) APISourceDescribe() *defs.APIPathSource {
	return &defs.APIPathSource{Type: "fake"}
}

func (p *fakePublisher) Close() {
	p.closed.Add(1)
}

func TestConcurrentPublishersNeverLeakOrphans(t *testing.T) {
	defer Stop()

	if err := Start(getFreeTCPPort(t), getFreeUDPPort(t)); err != nil {
		t.Fatalf("Start failed: %v", err)
	}

	const pathName = "publish/live"
	const rounds = 50
	const publishersPerRound = 8

	for round := 0; round < rounds; round++ {
		pubs := make([]*fakePublisher, publishersPerRound)
		var wg sync.WaitGroup
		start := make(chan struct{})

		for i := range pubs {
			pubs[i] = &fakePublisher{}
			wg.Add(1)
			go func(p *fakePublisher) {
				defer wg.Done()
				<-start
				_, err := globalServer.AddPublisher(defs.PathAddPublisherReq{
					Author: p,
					Desc: &description.Session{
						Medias: []*description.Media{{
							Type:    description.MediaTypeVideo,
							Formats: []format.Format{&format.H264{PayloadTyp: 96, PacketizationMode: 1}},
						}},
					},
					AccessRequest: defs.PathAccessRequest{Name: pathName},
				})
				if err != nil {
					t.Errorf("AddPublisher failed: %v", err)
				}
			}(pubs[i])
		}

		close(start)
		wg.Wait()

		globalServer.mu.Lock()
		current := globalServer.paths[pathName].publisher
		globalServer.mu.Unlock()

		open := 0
		for _, p := range pubs {
			switch closed := p.closed.Load(); {
			case closed == 0:
				open++
				if defs.Publisher(p) != current {
					t.Fatalf("round %d: orphaned publisher left open", round)
				}
			case closed > 1:
				t.Fatalf("round %d: publisher closed %d times", round, closed)
			}
		}
		if open != 1 {
			t.Fatalf("round %d: expected exactly 1 open publisher, got %d", round, open)
		}
	}
}
