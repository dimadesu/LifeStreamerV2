package com.dimadesu.lifestreamer.uvc;

import android.app.Dialog;
import android.hardware.usb.UsbDevice;
import android.os.Bundle;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatDialog;
import androidx.fragment.app.DialogFragment;

import com.dimadesu.lifestreamer.R;
import com.herohan.uvcapp.ICameraHelper;

import java.lang.ref.WeakReference;
import java.util.Collections;
import java.util.List;

public class DeviceListDialogFragment extends DialogFragment {

    private WeakReference<ICameraHelper> mCameraHelperWeak;
    private UsbDevice mUsbDevice;

    private OnDeviceItemSelectListener mOnDeviceItemSelectListener;

    public DeviceListDialogFragment() {
        // Required empty public constructor for orientation changes
    }

    public DeviceListDialogFragment(ICameraHelper cameraHelper, UsbDevice usbDevice) {
        mCameraHelperWeak = new WeakReference<>(cameraHelper);
        mUsbDevice = usbDevice;
    }

    @Override
    public void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (mCameraHelperWeak == null || mCameraHelperWeak.get() == null) {
            setShowsDialog(false);
            dismissAllowingStateLoss();
        }
    }

    @NonNull
    @Override
    public Dialog onCreateDialog(@Nullable Bundle savedInstanceState) {
        AppCompatDialog dialog = new AppCompatDialog(requireActivity(), R.style.AppTheme);
        if (mCameraHelperWeak == null || mCameraHelperWeak.get() == null) {
            return dialog;
        }
        List<UsbDevice> list = Collections.emptyList();
        List<UsbDevice> devices = mCameraHelperWeak.get().getDeviceList();
        if (devices != null) {
            list = devices;
        }

        View contentView = DeviceListDialogViews.createDialogView(
                dialog.getContext(),
                list,
                mUsbDevice,
                device -> {
                    if (mOnDeviceItemSelectListener != null) {
                        mOnDeviceItemSelectListener.onItemSelect(device);
                    }
                    dismiss();
                },
                this::dismiss
        );
        dialog.setContentView(contentView);
        Window window = dialog.getWindow();
        if (window != null) {
            // The Compose content draws its own rounded surface.
            window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            window.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        }
        return dialog;
    }

    public void setOnDeviceItemSelectListener(OnDeviceItemSelectListener listener) {
        mOnDeviceItemSelectListener = listener;
    }

    public interface OnDeviceItemSelectListener {
        void onItemSelect(UsbDevice usbDevice);
    }
}
