package com.gathin.tvhome;

import android.transition.ChangeBounds;
import android.transition.TransitionManager;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

/**
 * Round top buttons that grow into labelled pills while focused (scenic_home). The label is kept in the content
 * description, where screen readers look for it too.
 */
final class BubblePills {

    private static final long GROW_MS = 220L;

    private BubblePills() {
    }

    /** Makes a button a bubble. A focus listener already on it keeps working. */
    static void attach(TextView pill) {
        if (pill.length() > 0) pill.setContentDescription(pill.getText());
        shape(pill, false);
        View.OnFocusChangeListener before = pill.getOnFocusChangeListener();
        pill.setOnFocusChangeListener((view, focused) -> {
            if (before != null) before.onFocusChange(view, focused);
            // The header, not only the button row: the clock block beside it gives way too.
            ViewGroup header = (ViewGroup) view.getParent().getParent();
            TransitionManager.beginDelayedTransition(header, new ChangeBounds().setDuration(GROW_MS));
            shape(pill, focused);
        });
    }

    /** Changes a bubble's label, shown now only if it has focus. */
    static void label(TextView pill, CharSequence text) {
        pill.setContentDescription(text);
        if (pill.isFocused()) pill.setText(text);
    }

    private static void shape(TextView pill, boolean grown) {
        float density = pill.getResources().getDisplayMetrics().density;
        pill.setText(grown ? pill.getContentDescription() : null);
        pill.setPaddingRelative(Math.round((grown ? 16 : 10) * density), 0,
                Math.round((grown ? 20 : 10) * density), 0);
        pill.setCompoundDrawablePadding(grown ? Math.round(9 * density) : 0);
        ViewGroup.LayoutParams size = pill.getLayoutParams();
        size.width = grown ? ViewGroup.LayoutParams.WRAP_CONTENT : Math.round(42 * density);
        pill.setLayoutParams(size);
    }
}
