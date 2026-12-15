/*
 * Copyright 2026 Morphe.
 * See the included NOTICE file for GPLv3 Section 7 terms that apply to this code.
 */
package app.morphe.extension.music.patches.jam;

import android.content.Context;
import android.preference.Preference;
import android.util.AttributeSet;

/** Opens the one-time pairing instructions for the phone-hosted desktop remote. */
@SuppressWarnings({"deprecation", "unused"})
public final class RemoteControlPreference extends Preference {
    public RemoteControlPreference(Context context, AttributeSet attrs) {
        super(context, attrs);
        setPersistent(false);
    }

    @Override
    protected void onClick() {
        RemoteControlServer.showConnectionInfo(getContext());
    }
}
