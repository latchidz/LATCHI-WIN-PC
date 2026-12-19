// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 LATCHI contributors
package com.latchi.winpc.next.engine;

import android.content.Context;
import com.latchi.winpc.next.R;

/**
 * Strict finite state machine for the Windows virtual machine lifecycle.
 * All transitions are validated and logged to RuntimeLog.
 */
public enum VmState {
    IDLE,
    SELECTING_DISK,
    INSPECTING,
    CHECKING_STORAGE,
    IMPORTING,
    SYNCING_DISK,
    VALIDATING_DISK,
    DISK_READY,
    CHECKING_MEMORY,
    PREPARING_ENGINE,
    STARTING_SERVICE,
    STARTING_QEMU,
    CONNECTING_DISPLAY,
    RUNNING,
    SHUTTING_DOWN,
    STOPPED,
    ERROR;

    public boolean isRunning() {
        return this == STARTING_QEMU || this == CONNECTING_DISPLAY || this == RUNNING;
    }

    public boolean isTerminal() {
        return this == STOPPED || this == ERROR;
    }

    public boolean canStart() {
        return this == DISK_READY || this == STOPPED;
    }

    public String getLocalizedDescription(Context context) {
        switch (this) {
            case IDLE:
                return context.getString(R.string.status_no_disk);
            case SELECTING_DISK:
            case INSPECTING:
                return context.getString(R.string.inspecting_disk);
            case CHECKING_STORAGE:
            case IMPORTING:
            case SYNCING_DISK:
                return context.getString(R.string.importing_working_disk);
            case VALIDATING_DISK:
                return context.getString(R.string.validating_disk);
            case DISK_READY:
                return context.getString(R.string.disk_recognized);
            case CHECKING_MEMORY:
            case PREPARING_ENGINE:
                return context.getString(R.string.preparing_engine);
            case STARTING_SERVICE:
            case STARTING_QEMU:
                return context.getString(R.string.starting_qemu);
            case CONNECTING_DISPLAY:
                return context.getString(R.string.waiting_for_display_short);
            case RUNNING:
                return context.getString(R.string.vm_running);
            case SHUTTING_DOWN:
                return context.getString(R.string.vm_shutting_down);
            case STOPPED:
                return context.getString(R.string.vm_stopped);
            case ERROR:
            default:
                return context.getString(R.string.vm_error);
        }
    }
}
