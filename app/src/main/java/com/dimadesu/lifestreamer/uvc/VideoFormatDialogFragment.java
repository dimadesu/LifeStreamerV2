package com.dimadesu.lifestreamer.uvc;

import android.app.Dialog;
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
import com.serenegiant.usb.Format;
import com.serenegiant.usb.Size;

import java.util.List;

public class VideoFormatDialogFragment extends DialogFragment {

    private List<Format> mFormatList;
    private Size mSize;

    private OnVideoFormatSelectListener mOnVideoFormatSelectListener;

    public VideoFormatDialogFragment() {
        // Required empty public constructor for Fragment
    }

    public VideoFormatDialogFragment(List<Format> formatList, Size size) {
        mFormatList = formatList;
        mSize = size != null ? size.clone() : null;
    }

    @Override
    public void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (mSize == null) {
            setShowsDialog(false);
            dismissAllowingStateLoss();
        }
    }

    @NonNull
    @Override
    public Dialog onCreateDialog(@Nullable Bundle savedInstanceState) {
        AppCompatDialog dialog = new AppCompatDialog(requireActivity(), R.style.AppTheme);
        if (mSize == null) {
            return dialog;
        }
        View contentView = VideoFormatDialogViews.createDialogView(
                dialog.getContext(),
                mFormatList,
                mSize,
                size -> mSize = size,
                () -> {
                    if (mOnVideoFormatSelectListener != null) {
                        mOnVideoFormatSelectListener.onFormatSelect(mSize);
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

    public void setOnVideoFormatSelectListener(OnVideoFormatSelectListener listener) {
        this.mOnVideoFormatSelectListener = listener;
    }

    public interface OnVideoFormatSelectListener {
        void onFormatSelect(Size size);
    }
}
