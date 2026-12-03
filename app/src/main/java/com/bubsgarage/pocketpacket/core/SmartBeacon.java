package com.bubsgarage.pocketpacket.core;

/**
 * SmartBeaconing (HamHUD / Tony Arnerich KD7TA): beacon rarely when parked, more often the
 * faster you go, and right away after a real turn. Speeds in mph, times in seconds.
 */
public final class SmartBeacon {
    public int slowSpeed = 5, slowRate = 1800;      // at or below 5 mph: every 30 min
    public int fastSpeed = 60, fastRate = 90;       // at or above 60 mph: every 90 s
    public int minTurnTime = 30;                     // never corner-peg more often than this
    public int minTurnAngle = 28;                    // degrees
    public int turnSlope = 240;                      // added angle at low speed (degrees * mph)

    /** Seconds between beacons at this speed. */
    public int rate(double mph) {
        if (mph <= slowSpeed) return slowRate;
        if (mph >= fastSpeed) return fastRate;
        return (int) Math.round(fastRate * fastSpeed / mph);
    }

    /**
     * Is a beacon due? lastCourse/course in degrees (-1 unknown).
     * @param sinceLast seconds since the last beacon
     */
    public boolean due(long sinceLast, double mph, int lastCourse, int course) {
        if (sinceLast >= rate(mph)) return true;
        if (mph > slowSpeed && lastCourse >= 0 && course >= 0 && sinceLast >= minTurnTime) {
            int turn = Math.abs(course - lastCourse) % 360;
            if (turn > 180) turn = 360 - turn;
            double threshold = minTurnAngle + turnSlope / mph;
            return turn > threshold;
        }
        return false;
    }
}
