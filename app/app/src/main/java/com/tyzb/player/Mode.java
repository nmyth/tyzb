package com.tyzb.player;

final class Mode {
    static final boolean TV = BuildConfig.TV;

    private Mode() {}

    static int cardHeightDp() {
        return TV ? 172 : 138;
    }

    static float teamsSp() {
        return TV ? 19f : 15f;
    }

    static float scoreSp() {
        return TV ? 26f : 21f;
    }

    static float leagueSp() {
        return TV ? 13f : 11f;
    }

    static float metaSp() {
        return TV ? 12f : 10f;
    }

    static int cardPadXDp() {
        return TV ? 18 : 13;
    }

    static int cardPadYDp() {
        return TV ? 14 : 11;
    }

    static float cardRadiusDp() {
        return TV ? 18f : 16f;
    }

    static int columns(int widthDp) {
        if (TV) {
            return Math.max(3, Math.min(6, widthDp / 340));
        }
        return Math.max(2, Math.min(6, widthDp / 200));
    }
}
