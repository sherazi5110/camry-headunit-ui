package com.camryhu.launcher.nav;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Finds the fastest way between two points on the RoadGraph (A* on travel time) and turns it
 * into a line to draw and follow plus spoken-style steps. Plain Java, no Android.
 */
public final class Router {
    final RoadGraph g;
    /* Grid of edges for finding the road nearest a point. Cell = 0.01 degree (about 1 km). */
    private static final double CELL = 0.01;
    private final int gx0, gy0, gw, gh;
    private final int[] cellStart, cellEdges;

    public Router(RoadGraph g) {
        this.g = g;
        int minX = Integer.MAX_VALUE, minY = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE, maxY = Integer.MIN_VALUE;
        for (int i = 0; i < g.n; i++) {
            int x = cx(g.lon[i]), y = cy(g.lat[i]);
            if (x < minX) minX = x; if (x > maxX) maxX = x;
            if (y < minY) minY = y; if (y > maxY) maxY = y;
        }
        if (g.n == 0) { minX = minY = 0; maxX = maxY = 0; }
        gx0 = minX; gy0 = minY; gw = maxX - minX + 1; gh = maxY - minY + 1;
        // Count, then fill: each edge goes in every cell its shape passes through (one-way twins share; keep one).
        int[] count = new int[gw * gh + 1];
        boolean[] skip = new boolean[g.e];
        for (int e = 0; e < g.e; e++) {
            int t = g.twin(e);
            if (t >= 0 && t < e) { skip[e] = true; continue; }
            forCells(e, c -> count[c + 1]++);
        }
        for (int i = 0; i < gw * gh; i++) count[i + 1] += count[i];
        cellStart = count.clone();
        cellEdges = new int[count[gw * gh]];
        int[] fill = Arrays.copyOf(count, gw * gh);
        for (int e = 0; e < g.e; e++) {
            if (skip[e]) continue;
            final int ee = e;
            forCells(e, c -> cellEdges[fill[c]++] = ee);
        }
    }

    private interface CellFn { void on(int cell); }

    private int cx(int lon) { return (int) Math.floor(lon * 1e-6 / CELL); }
    private int cy(int lat) { return (int) Math.floor(lat * 1e-6 / CELL); }

    private void forCells(int e, CellFn fn) {
        int pts = g.points(e);
        int last = -1;
        for (int i = 0; i < pts; i++) {
            int x = cx(g.pLon(e, i)) - gx0, y = cy(g.pLat(e, i)) - gy0;
            if (i > 0) {
                // fill the box between this point and the one before (segments rarely span 2+ cells)
                int px = cx(g.pLon(e, i - 1)) - gx0, py = cy(g.pLat(e, i - 1)) - gy0;
                for (int xx = Math.min(x, px); xx <= Math.max(x, px); xx++)
                    for (int yy = Math.min(y, py); yy <= Math.max(y, py); yy++) {
                        int c = yy * gw + xx;
                        if (c != last && xx >= 0 && yy >= 0 && xx < gw && yy < gh) { fn.on(c); last = c; }
                    }
            }
        }
    }

    /* ---------------- snapping a point to the nearest road ---------------- */

    /** A point on a road: edge, the segment along it, and how far along the edge (metres). */
    public static final class Snap {
        public int edge, seg;
        public double along, dist;   // metres from the edge's start; metres from the point asked
        public int lat, lon;         // the point on the road
    }

    /**
     * The nearest road to a point, or null if none within maxM metres.
     * heading >= 0: prefer roads going that way (the car's direction), so a reroute doesn't
     * start with a U-turn or pick the road you're driving under.
     */
    public Snap snap(int lat, int lon, double maxM, double heading) {
        Snap best = null;
        double bestScore = Double.MAX_VALUE;
        int x0 = cx(lon) - gx0, y0 = cy(lat) - gy0;
        int maxRing = (int) Math.ceil(maxM / 1000.0) + 1;
        for (int ring = 0; ring <= maxRing; ring++) {
            for (int dy = -ring; dy <= ring; dy++) for (int dx = -ring; dx <= ring; dx++) {
                if (Math.max(Math.abs(dx), Math.abs(dy)) != ring) continue;
                int x = x0 + dx, y = y0 + dy;
                if (x < 0 || y < 0 || x >= gw || y >= gh) continue;
                int c = y * gw + x;
                for (int k = cellStart[c]; k < cellStart[c + 1]; k++) {
                    int e = cellEdges[k];
                    Snap s = project(e, lat, lon);
                    if (s.dist > maxM) continue;
                    // the twin (other direction) is the same line; pick the one going the car's way
                    int t = g.twin(e);
                    if (heading >= 0) {
                        double be = segBearing(e, s.seg);
                        double d1 = angle(be, heading);
                        if (t >= 0 && d1 > 90) { s = flip(s, e, t); d1 = 180 - d1; }
                        if (t < 0 && d1 > 100) continue; // one-way road the wrong way
                        double score = s.dist + d1 * 0.4; // 10 degrees off ~ 4 m further away
                        if (score < bestScore) { bestScore = score; best = s; }
                    } else if (s.dist < bestScore) { bestScore = s.dist; best = s; }
                }
            }
            // a nearer road can't be in a further ring once we have one this close
            if (best != null && (ring + 0.0) * 1000 * 0.9 > best.dist + 50) break;
        }
        return best;
    }

    private Snap flip(Snap s, int e, int t) {
        Snap r = new Snap();
        r.edge = t;
        int pts = g.points(e);
        r.seg = pts - 2 - s.seg;
        r.along = g.lenDm[e] / 10.0 - s.along;
        r.dist = s.dist; r.lat = s.lat; r.lon = s.lon;
        return r;
    }

    static double angle(double a, double b) {
        double d = Math.abs(a - b) % 360;
        return d > 180 ? 360 - d : d;
    }

    double segBearing(int e, int seg) {
        return RoadGraph.bearing(g.pLat(e, seg), g.pLon(e, seg), g.pLat(e, seg + 1), g.pLon(e, seg + 1));
    }

    /** Closest point on an edge's shape to (lat, lon). */
    Snap project(int e, int lat, int lon) {
        Snap s = new Snap();
        s.edge = e;
        s.dist = Double.MAX_VALUE;
        double cos = Math.cos(Math.toRadians(lat * 1e-6));
        double run = 0;
        int pts = g.points(e);
        for (int i = 0; i + 1 < pts; i++) {
            int aLat = g.pLat(e, i), aLon = g.pLon(e, i), bLat = g.pLat(e, i + 1), bLon = g.pLon(e, i + 1);
            double ax = aLon * cos, ay = aLat, bx = bLon * cos, by = bLat, px = lon * cos, py = lat;
            double dx = bx - ax, dy = by - ay, l2 = dx * dx + dy * dy;
            double t = l2 == 0 ? 0 : Math.max(0, Math.min(1, ((px - ax) * dx + (py - ay) * dy) / l2));
            int qLat = (int) Math.round(aLat + (bLat - aLat) * t), qLon = (int) Math.round(aLon + (bLon - aLon) * t);
            double d = RoadGraph.dist(lat, lon, qLat, qLon);
            double segLen = RoadGraph.dist(aLat, aLon, bLat, bLon);
            if (d < s.dist) { s.dist = d; s.seg = i; s.along = run + segLen * t; s.lat = qLat; s.lon = qLon; }
            run += segLen;
        }
        // shape lengths and the stored edge length differ by rounding: keep 'along' inside the edge
        s.along = Math.min(s.along, g.lenDm[e] / 10.0);
        return s;
    }

    /* ---------------- route search ---------------- */

    private double[] best;      // travel time (ds) to each node
    private int[] via;          // edge used to reach each node
    private int[] stamp;        // search number that last touched a node (so arrays needn't be cleared)
    private int search;

    /** Result of a search: the edges driven, start and end snaps, and totals. */
    public static final class Path {
        public Snap start, end;
        public int[] edges;      // in order; the first and last are partly driven
        public double meters, seconds;
    }

    /** Fastest route from a to b, or null when they aren't connected. */
    public synchronized Path route(Snap a, Snap b) {
        if (best == null) { best = new double[g.n]; via = new int[g.n]; stamp = new int[g.n]; }
        search++;
        // Same edge, target ahead: just drive along it.
        Path direct = null;
        if (a.edge == b.edge && b.along >= a.along) {
            direct = new Path();
            direct.start = a; direct.end = b; direct.edges = new int[]{a.edge};
            direct.meters = b.along - a.along;
            direct.seconds = g.timeDs[a.edge] / 10.0 * frac(a.edge, b.along - a.along);
        }
        // Target edges: b's edge (reach its start, drive b.along) and its twin.
        int tw = g.twin(b.edge);
        Snap bt = tw >= 0 ? flip(b, b.edge, tw) : null;
        double goalCost = direct != null ? direct.seconds * 10 : Double.MAX_VALUE;
        int goalNode = -1, goalEdge = -1;

        Heap heap = new Heap(1024);
        // Start: the rest of a's edge to its end node (and, on a two-way road, back to its start
        // node: only used if nothing else works, because turning round costs a minute).
        double c0 = g.timeDs[a.edge] * frac(a.edge, g.lenDm[a.edge] / 10.0 - a.along);
        relax(g.to[a.edge], c0, a.edge, heap, b);
        int at = g.twin(a.edge);
        if (at >= 0) relax(g.from[a.edge], g.timeDs[at] * frac(at, a.along) + 600, -2 - at, heap, b);

        double hScale = 1.0 / g.maxSpeed;
        while (heap.size > 0) {
            int u = heap.pop();
            if (u < 0) break;
            double gu = best[u];
            if (gu + h(u, b, hScale) >= goalCost) break;
            for (int k = g.first[u]; k < g.first[u + 1]; k++) {
                // finishing on the target edge?
                if (k == b.edge || (bt != null && k == bt.edge)) {
                    Snap tgt = k == b.edge ? b : bt;
                    double c = gu + g.timeDs[k] * frac(k, tgt.along);
                    if (c < goalCost) { goalCost = c; goalNode = u; goalEdge = k; }
                }
                // no U-turn straight back the way we came, unless it's a dead end
                int in = via[u];
                if (in >= 0 && g.to[k] == g.from[in] && g.lenDm[k] == g.lenDm[in] && g.first[u + 1] - g.first[u] > 1) continue;
                relax(g.to[k], gu + g.timeDs[k], k, heap, b);
            }
        }
        if (goalNode < 0) return direct;
        // walk back
        List<Integer> rev = new ArrayList<>();
        rev.add(goalEdge);
        int u = goalNode;
        int guard = 0;
        while (guard++ < g.n) {
            int e = via[u];
            if (e == -1) break;
            if (e <= -2) { rev.add(-2 - e); break; } // started by turning round
            rev.add(e);
            if (e == a.edge) break;
            u = g.from[e];
        }
        Path p = new Path();
        p.edges = new int[rev.size()];
        for (int i = 0; i < rev.size(); i++) p.edges[i] = rev.get(rev.size() - 1 - i);
        p.start = p.edges[0] == a.edge ? a : flip(a, a.edge, p.edges[0]);
        p.end = goalEdge == b.edge ? b : bt;
        p.seconds = goalCost / 10.0;
        double m = 0;
        for (int i = 0; i < p.edges.length; i++) m += g.lenDm[p.edges[i]] / 10.0;
        if (p.edges.length == 1) m = p.end.along - p.start.along;
        else { m -= p.start.along; m -= g.lenDm[p.edges[p.edges.length - 1]] / 10.0 - p.end.along; }
        p.meters = m;
        return p;
    }

    private double frac(int e, double meters) {
        double len = g.lenDm[e] / 10.0;
        return len <= 0 ? 0 : Math.max(0, Math.min(1, meters / len));
    }

    /** Lowest possible time left from node u to the target, in deciseconds (straight line at top speed). */
    private double h(int u, Snap b, double scale) {
        return RoadGraph.dist(g.lat[u], g.lon[u], b.lat, b.lon) * scale;
    }

    private void relax(int v, double c, int edge, Heap heap, Snap target) {
        if (stamp[v] != search) { stamp[v] = search; best[v] = Double.MAX_VALUE; via[v] = -1; }
        if (c < best[v]) {
            best[v] = c;
            via[v] = edge;
            heap.push(v, c + h(v, target, 1.0 / g.maxSpeed), c);
        }
    }

    /** Binary heap of node ids by estimated total; entries made stale by a better path are skipped. */
    private final class Heap {
        int[] node; double[] key, gv; int size;
        Heap(int cap) { node = new int[cap]; key = new double[cap]; gv = new double[cap]; }
        void push(int v, double k, double gval) {
            if (size == node.length) {
                node = Arrays.copyOf(node, size * 2); key = Arrays.copyOf(key, size * 2); gv = Arrays.copyOf(gv, size * 2);
            }
            int i = size++;
            while (i > 0) {
                int p = (i - 1) >> 1;
                if (key[p] <= k) break;
                node[i] = node[p]; key[i] = key[p]; gv[i] = gv[p]; i = p;
            }
            node[i] = v; key[i] = k; gv[i] = gval;
        }
        /** Next node to expand, or -1 when only stale entries were left. */
        int pop() {
            while (size > 0) {
                int v = node[0];
                double gval = gv[0];
                int last = --size;
                if (last > 0) {
                    int lv = node[last]; double lk = key[last], lg = gv[last];
                    int i = 0;
                    while (true) {
                        int c = 2 * i + 1;
                        if (c >= last) break;
                        if (c + 1 < last && key[c + 1] < key[c]) c++;
                        if (key[c] >= lk) break;
                        node[i] = node[c]; key[i] = key[c]; gv[i] = gv[c]; i = c;
                    }
                    node[i] = lv; key[i] = lk; gv[i] = lg;
                }
                if (gval <= best[v] + 1e-6) return v;
            }
            return -1;
        }
    }
}
