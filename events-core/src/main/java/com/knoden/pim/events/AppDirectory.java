package com.knoden.pim.events;

import java.util.List;

/**
 * Capability interface answering "which apps does this person have" without the asking module
 * depending on the apps runtime, which implements it. The general chat names them: asked "what apps
 * do I have here?", the model said it had no information about the apps installed (demo
 * walk-through, 2026-12-05).
 */
public interface AppDirectory {

    /**
     * The everyday apps shown to the profile bound to this thread, by the names their buttons carry,
     * in the app menu's order: not the AI itself, nor the settings pages under MORE.
     */
    List<String> appsShown();
}
