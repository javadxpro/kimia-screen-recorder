package com.kimia.recorder

import android.app.Application

/**
 * Application entry point. Deliberately empty of behaviour: all state lives
 * in RecordingStateBus (service-owned) and RecorderSettings (SharedPreferences).
 * There is no analytics, crash-reporting, or networking SDK - by design.
 */
class KimiaApp : Application()
