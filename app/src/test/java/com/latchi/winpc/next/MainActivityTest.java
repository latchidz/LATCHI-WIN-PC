// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 LATCHI contributors
package com.latchi.winpc.next;

import static org.junit.Assert.*;
import android.widget.Button;
import com.latchi.winpc.next.ui.MainActivity;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;

/** Smoke test: first-run screen launches and exposes the disk picker. */
@RunWith(RobolectricTestRunner.class)
public class MainActivityTest {
    @Test public void firstRunScreenShowsDiskPicker() {
        MainActivity a = Robolectric.buildActivity(MainActivity.class).create().get();
        boolean found = false;
        android.view.View root = a.findViewById(android.R.id.content);
        java.util.ArrayList<android.view.View> stack = new java.util.ArrayList<>();
        stack.add(root);
        while (!stack.isEmpty()) {
            android.view.View v = stack.remove(stack.size() - 1);
            if (v instanceof Button && a.getString(R.string.pick_disk).contentEquals(((Button) v).getText())) found = true;
            if (v instanceof android.view.ViewGroup)
                for (int i = 0; i < ((android.view.ViewGroup) v).getChildCount(); i++)
                    stack.add(((android.view.ViewGroup) v).getChildAt(i));
        }
        assertTrue("disk picker button must be visible on first run", found);
    }
}
