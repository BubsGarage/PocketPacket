package com.bubsgarage.pocketpacket.core;

import java.util.ArrayList;
import java.util.LinkedList;
import java.util.List;

/** Stations, objects and items heard on APRS, newest first. */
public final class AprsStations {
    public static final class Station {
        public String name;
        public String source;              // who sent it (differs from name for objects/items)
        public Aprs.Type type;
        public boolean hasPos;
        public double lat, lon;
        public char symTable = '/', symCode = ' ';
        public int course = -1, speed = -1;
        public int altitude = Integer.MIN_VALUE;
        public String comment = "", status = "", micE = "", path = "";
        public long first, last;
        public int count;
        public final LinkedList<String> packets = new LinkedList<>();   // recent raw packets, newest first

        Station copy() {
            Station s = new Station();
            s.name = name; s.source = source; s.type = type; s.hasPos = hasPos; s.lat = lat; s.lon = lon;
            s.symTable = symTable; s.symCode = symCode; s.course = course; s.speed = speed;
            s.altitude = altitude; s.comment = comment; s.status = status; s.micE = micE; s.path = path;
            s.first = first; s.last = last; s.count = count; s.packets.addAll(packets);
            return s;
        }
    }

    private static final int MAX = 300;
    private final LinkedList<Station> list = new LinkedList<>();

    /** Record a report; returns the station (copy) or null if nothing to show. */
    public synchronized Station update(Aprs.Report r, long now) {
        if (r == null) return null;
        switch (r.type) {
            case MESSAGE:
            case ACK:
            case REJ:
                return null;              // messages aren't stations
            default:
                break;
        }
        String name = r.name.isEmpty() ? r.source : r.name;
        if (r.killed) {                    // deleted object / item
            list.removeIf(s -> s.name.equalsIgnoreCase(name));
            return null;
        }
        Station s = null;
        for (java.util.Iterator<Station> it = list.iterator(); it.hasNext(); ) {
            Station x = it.next();
            if (x.name.equalsIgnoreCase(name)) {
                s = x;
                it.remove();
                break;
            }
        }
        if (s == null) {
            s = new Station();
            s.name = name;
            s.first = now;
        }
        s.source = r.source;
        s.type = r.type;
        s.path = r.path;
        if (r.hasPos) {
            s.hasPos = true;
            s.lat = r.lat;
            s.lon = r.lon;
            s.symTable = r.symTable;
            s.symCode = r.symCode;
            s.course = r.course;
            s.speed = r.speed;
            if (r.altitude != Integer.MIN_VALUE) s.altitude = r.altitude;
            if (!r.comment.isEmpty()) s.comment = r.comment;
            s.micE = r.micEStatus;
        } else if (r.type == Aprs.Type.STATUS) {
            s.status = r.comment;
        } else if (!r.comment.isEmpty() && s.comment.isEmpty()) {
            s.comment = r.comment;
        }
        s.last = now;
        s.count++;
        s.packets.addFirst(r.tnc2);
        while (s.packets.size() > 10) s.packets.removeLast();
        list.addFirst(s);
        while (list.size() > MAX) list.removeLast();
        return s.copy();
    }

    public synchronized List<Station> all() {
        List<Station> out = new ArrayList<>();
        for (Station s : list) out.add(s.copy());
        return out;
    }

    public synchronized Station get(String name) {
        for (Station s : list) if (s.name.equalsIgnoreCase(name)) return s.copy();
        return null;
    }

    public synchronized int size() {
        return list.size();
    }

    public synchronized void clear() {
        list.clear();
    }
}
