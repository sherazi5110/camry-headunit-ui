package com.camryhu.launcher.nav;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;

/**
 * The road network from route.bin (made by tools/navmap/build_nav.py), held in plain arrays.
 * Edges are one-way: a two-way road is two edges. Shape points between junctions are kept
 * so the route can be drawn and followed along curves.
 * Plain Java (no Android), so it can be tested on a desktop.
 */
public final class RoadGraph {
    public final int n, e;
    public final int[] lat, lon;          // node position, degrees * 1e6
    public final int[] first;             // first edge of each node; edges of node i: first[i] .. first[i+1]-1
    public final int[] to, lenDm, timeDs, name, geoFirst;
    public final short[] geoCount;
    public final byte[] cls, flags;
    public final int[] gLat, gLon;        // shape points
    public final String[] names;
    /** The fastest any road is (for the A* estimate), in metres per decisecond. */
    final double maxSpeed;

    public static final int ROUNDABOUT = 1, UNSEALED = 2, LINK = 4, TOLL = 8, TUNNEL = 16, BRIDGE = 32;

    public RoadGraph(File f) throws IOException {
        try (RandomAccessFile raf = new RandomAccessFile(f, "r"); FileChannel ch = raf.getChannel()) {
            ByteBuffer b = ch.map(FileChannel.MapMode.READ_ONLY, 0, ch.size()).order(ByteOrder.LITTLE_ENDIAN);
            byte[] magic = new byte[4];
            b.get(magic);
            if (!"CHR2".equals(new String(magic, StandardCharsets.US_ASCII))) throw new IOException("Not a road network file");
            int version = b.getInt();
            if (version != 2) throw new IOException("Road network file version " + version + " is not supported");
            n = b.getInt(); e = b.getInt();
            int g = b.getInt(), s = b.getInt();
            lat = ints(b, n); lon = ints(b, n);
            first = ints(b, n + 1);
            to = ints(b, e); lenDm = ints(b, e); timeDs = ints(b, e); name = ints(b, e); geoFirst = ints(b, e);
            geoCount = new short[e]; b.asShortBuffer().get(geoCount); b.position(b.position() + 2 * e);
            cls = new byte[e]; b.get(cls);
            flags = new byte[e]; b.get(flags);
            gLat = ints(b, g); gLon = ints(b, g);
            names = new String[s];
            for (int i = 0; i < s; i++) {
                int len = b.getInt();
                byte[] bs = new byte[len];
                b.get(bs);
                names[i] = new String(bs, StandardCharsets.UTF_8);
            }
        }
        double best = 0;
        for (int i = 0; i < e; i++) if (timeDs[i] > 0) best = Math.max(best, lenDm[i] / 10.0 / timeDs[i]);
        maxSpeed = Math.max(best, 1.0);
        from = new int[e];
        for (int i = 0; i < n; i++) for (int k = first[i]; k < first[i + 1]; k++) from[k] = i;
    }

    /** The node each edge starts at. */
    public final int[] from;

    private static int[] ints(ByteBuffer b, int count) {
        int[] a = new int[count];
        b.asIntBuffer().get(a);
        b.position(b.position() + 4 * count);
        return a;
    }

    /** Road name of an edge ("" if none). The OSM name and road number are stored as "name\u0001ref". */
    public String roadName(int edge) {
        int i = name[edge];
        if (i < 0) return "";
        String s = names[i];
        int k = s.indexOf('\u0001');
        return k < 0 ? s : s.substring(0, k);
    }

    /** Road number ("Stuart Highway" → "1"), or "". */
    public String roadRef(int edge) {
        int i = name[edge];
        if (i < 0) return "";
        String s = names[i];
        int k = s.indexOf('\u0001');
        return k < 0 ? "" : s.substring(k + 1);
    }

    /** Number of points along an edge, both ends included. */
    public int points(int edge) { return geoCount[edge] + 2; }

    /** Latitude * 1e6 of point i along an edge (0 = start node, points-1 = end node). */
    public int pLat(int edge, int i) {
        if (i == 0) return lat[from[edge]];
        int c = geoCount[edge];
        if (i > c) return lat[to[edge]];
        return gLat[geoFirst[edge] + i - 1];
    }

    public int pLon(int edge, int i) {
        if (i == 0) return lon[from[edge]];
        int c = geoCount[edge];
        if (i > c) return lon[to[edge]];
        return gLon[geoFirst[edge] + i - 1];
    }

    /** The same road the other way (b→a with the same shape), or -1 for a one-way road. */
    public int twin(int edge) {
        int a = from[edge], b = to[edge];
        for (int k = first[b]; k < first[b + 1]; k++) {
            if (to[k] == a && lenDm[k] == lenDm[edge] && name[k] == name[edge] && geoCount[k] == geoCount[edge]) return k;
        }
        return -1;
    }

    /* ---------------- geometry helpers ---------------- */

    static final double R = 6371008.8;

    /** Metres between two points given in degrees * 1e6 (fast, good to a fraction of a percent at these distances). */
    public static double dist(int lat1, int lon1, int lat2, int lon2) {
        double la1 = lat1 * 1e-6, la2 = lat2 * 1e-6;
        double x = Math.toRadians((lon2 - lon1) * 1e-6) * Math.cos(Math.toRadians((la1 + la2) / 2));
        double y = Math.toRadians(la2 - la1);
        return Math.sqrt(x * x + y * y) * R;
    }

    /** Compass bearing in degrees from point 1 to point 2. */
    public static double bearing(int lat1, int lon1, int lat2, int lon2) {
        double la1 = Math.toRadians(lat1 * 1e-6), la2 = Math.toRadians(lat2 * 1e-6);
        double dl = Math.toRadians((lon2 - lon1) * 1e-6);
        double y = Math.sin(dl) * Math.cos(la2);
        double x = Math.cos(la1) * Math.sin(la2) - Math.sin(la1) * Math.cos(la2) * Math.cos(dl);
        double b = Math.toDegrees(Math.atan2(y, x));
        return b < 0 ? b + 360 : b;
    }
}
