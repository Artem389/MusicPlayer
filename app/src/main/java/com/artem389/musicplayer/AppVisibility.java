package com.artem389.musicplayer;

public final class AppVisibility {
    private static int startedActivities;

    private AppVisibility() {
    }

    public static void onActivityStarted() {
        startedActivities++;
    }

    public static void onActivityStopped() {
        if (startedActivities > 0) {
            startedActivities--;
        }
    }

    public static boolean isVisible() {
        return startedActivities > 0;
    }
}
