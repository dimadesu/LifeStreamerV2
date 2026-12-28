package com.dimadesu.lifestreamer.uvc;

import android.app.Dialog;
import android.os.Bundle;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.DialogFragment;

import com.dimadesu.lifestreamer.utils.DialogUtils;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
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
        MaterialAlertDialogBuilder builder = DialogUtils.materialDialogBuilder(requireActivity());
        if (mSize == null) {
            return builder.create();
        }
        View contentView = VideoFormatDialogViews.create(
                builder.getContext(),
                mFormatList,
                mSize,
                size -> mSize = size
        );

        android.widget.TextView titleView = new android.widget.TextView(builder.getContext());
        titleView.setText("Video Format");
        titleView.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 16);
        titleView.setTypeface(titleView.getTypeface(), android.graphics.Typeface.BOLD);
        android.util.TypedValue tv = new android.util.TypedValue();
        if (builder.getContext().getTheme().resolveAttribute(android.R.attr.textColorPrimary, tv, true)) {
            titleView.setTextColor(androidx.core.content.ContextCompat.getColor(builder.getContext(), tv.resourceId));
        }
        float d = getResources().getDisplayMetrics().density;
        titleView.setPadding((int) (24 * d), (int) (16 * d), (int) (24 * d), (int) (4 * d));
        builder.setCustomTitle(titleView);
        // Reduce top/bottom insets so the dialog can use more of the screen height and
        // the content is visible without scrolling.
        builder.setBackgroundInsetTop(0);
        builder.setBackgroundInsetBottom(0);
        builder.setView(contentView);
        builder.setPositiveButton("OK", (dialog, which) -> {
            if (mOnVideoFormatSelectListener != null) {
                mOnVideoFormatSelectListener.onFormatSelect(mSize);
            }
            dismiss();
        });
        builder.setNegativeButton("Cancel", (dialog, which) -> dismiss());
        return builder.create();
    }

    public void setOnVideoFormatSelectListener(OnVideoFormatSelectListener listener) {
        this.mOnVideoFormatSelectListener = listener;
    }

    public interface OnVideoFormatSelectListener {
        void onFormatSelect(Size size);
    }
}
