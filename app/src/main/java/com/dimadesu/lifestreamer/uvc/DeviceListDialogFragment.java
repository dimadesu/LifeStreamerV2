package com.dimadesu.lifestreamer.uvc;

import android.app.Dialog;
import android.hardware.usb.UsbDevice;
import android.os.Bundle;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.DialogFragment;

import com.dimadesu.lifestreamer.utils.DialogUtils;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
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
        MaterialAlertDialogBuilder builder = DialogUtils.materialDialogBuilder(requireActivity());
        if (mCameraHelperWeak == null || mCameraHelperWeak.get() == null) {
            return builder.create();
        }
        List<UsbDevice> list = Collections.emptyList();
        if (mCameraHelperWeak != null && mCameraHelperWeak.get() != null) {
            List<UsbDevice> devices = mCameraHelperWeak.get().getDeviceList();
            if (devices != null) {
                list = devices;
            }
        }

        View contentView = DeviceListDialogViews.create(
                builder.getContext(),
                list,
                mUsbDevice,
                device -> {
                    if (mOnDeviceItemSelectListener != null) {
                        mOnDeviceItemSelectListener.onItemSelect(device);
                    }
                    dismiss();
                }
        );

        builder.setTitle("Select Device");
        builder.setView(contentView);
        builder.setNegativeButton("Cancel", (dialog, which) -> dismiss());
        return builder.create();
    }

    public void setOnDeviceItemSelectListener(OnDeviceItemSelectListener listener) {
        mOnDeviceItemSelectListener = listener;
    }

    public interface OnDeviceItemSelectListener {
        void onItemSelect(UsbDevice usbDevice);
    }
}
