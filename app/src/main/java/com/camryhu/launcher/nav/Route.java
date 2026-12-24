package com.camryhu.launcher.nav;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * A route ready to drive: the line (with distance from the start at every point) and the steps.
 * Built from a Router.Path. Plain Java, no Android.
 */
public final class Route {
    /** Points along the route, degrees * 1e6, and metres from the start at each. */
    public final int[] lat, lon;
    public final double[] at;
    public final List<Step> steps = new ArrayList<>();
    public final double meters, seconds;
    /** Each route point's travel time from the start (s), for an arrival time that follows the roads' speeds. */
    public final double[] time;
    public final boolean unsealed;

    public static final class Step {
        public String type;      // depart, turn, continue, keep, roundabout, exit, merge, uturn, arrive
        public String mod = "";  // left, right, slight left, sharp right, straight ...
        public int exit;         // roundabout exit number
        public String road = "", ref = "";
        public int point;        // index into the route line where it happens
        public double at;        // metres from the start
        public boolean unsealed; // the road after this step is dirt or gravel
        public String text;      // "Turn left onto Smith Street"
        public String spoken;    // the same for the voice, with road numbers read out
    }

    public Route(Router r, Router.Path p, int destLat, int destLon) {
        RoadGraph g = r.g;
        List<int[]> pts = new ArrayList<>();
        List<Double> tm = new ArrayList<>();
        // node index into pts at each edge change (the junction), for steps
        int[] junction = new int[p.edges.length];
        double tAcc = 0;
        boolean anyDirt = false;
        for (int i = 0; i < p.edges.length; i++) {
            int e = p.edges[i];
            int n = g.points(e);
            int s0 = i == 0 ? p.start.seg + 1 : 1;
            int s1 = i == p.edges.length - 1 ? p.end.seg : n - 1;
            if (i == 0) { pts.add(new int[]{p.start.lat, p.start.lon}); tm.add(0.0); }
            double speed = g.timeDs[e] > 0 ? g.lenDm[e] / (double) g.timeDs[e] : 10; // m/s
            if ((g.flags[e] & RoadGraph.UNSEALED) != 0) anyDirt = true;
            for (int k = s0; k <= s1; k++) {
                int[] q = {g.pLat(e, k), g.pLon(e, k)};
                int[] last = pts.get(pts.size() - 1);
                double d = RoadGraph.dist(last[0], last[1], q[0], q[1]);
                if (d < 0.01) continue;
                tAcc += d / speed;
                pts.add(q); tm.add(tAcc);
            }
            if (i == p.edges.length - 1) {
                int[] last = pts.get(pts.size() - 1);
                double d = RoadGraph.dist(last[0], last[1], p.end.lat, p.end.lon);
                if (d >= 0.01) { tAcc += d / speed; pts.add(new int[]{p.end.lat, p.end.lon}); tm.add(tAcc); }
            }
            junction[i] = pts.size() - 1; // end of edge i = the node where edge i+1 starts
        }
        int n = pts.size();
        lat = new int[n]; lon = new int[n]; at = new double[n]; time = new double[n];
        for (int i = 0; i < n; i++) {
            lat[i] = pts.get(i)[0]; lon[i] = pts.get(i)[1]; time[i] = tm.get(i);
            at[i] = i == 0 ? 0 : at[i - 1] + RoadGraph.dist(lat[i - 1], lon[i - 1], lat[i], lon[i]);
        }
        meters = at[n - 1];
        seconds = tAcc;
        unsealed = anyDirt;
        buildSteps(r, p, junction, destLat, destLon);
    }

    private static String ordinal(int n) {
        String[] w = {"", "first", "second", "third", "fourth", "fifth", "sixth", "seventh", "eighth"};
        return n > 0 && n < w.length ? w[n] : n + "th";
    }

    private static String compass(double b) {
        String[] c = {"north", "north-east", "east", "south-east", "south", "south-west", "west", "north-west"};
        return c[(int) Math.round(b / 45.0) % 8];
    }

    /** Turn angle at node: + right, - left, degrees. */
    private static double turn(double inB, double outB) {
        double d = outB - inB;
        while (d > 180) d -= 360;
        while (d <= -180) d += 360;
        return d;
    }

    private double inBearing(RoadGraph g, int e) {
        int n = g.points(e);
        // look back a few metres so a tiny kink at the junction doesn't count as the direction
        int la = g.pLat(e, n - 1), lo = g.pLon(e, n - 1);
        for (int k = n - 2; k >= 0; k--) {
            if (RoadGraph.dist(g.pLat(e, k), g.pLon(e, k), la, lo) > 12 || k == 0)
                return RoadGraph.bearing(g.pLat(e, k), g.pLon(e, k), la, lo);
        }
        return 0;
    }

    private double outBearing(RoadGraph g, int e) {
        int n = g.points(e);
        int la = g.pLat(e, 0), lo = g.pLon(e, 0);
        for (int k = 1; k < n; k++) {
            if (RoadGraph.dist(la, lo, g.pLat(e, k), g.pLon(e, k)) > 12 || k == n - 1)
                return RoadGraph.bearing(la, lo, g.pLat(e, k), g.pLon(e, k));
        }
        return 0;
    }

    private void buildSteps(Router r, Router.Path p, int[] junction, int destLat, int destLon) {
        RoadGraph g = r.g;
        int e0 = p.edges[0];
        Step dep = new Step();
        dep.type = "depart";
        dep.road = g.roadName(e0); dep.ref = g.roadRef(e0);
        dep.point = 0; dep.at = 0;
        dep.unsealed = (g.flags[e0] & RoadGraph.UNSEALED) != 0;
        double b0 = n() > 1 ? RoadGraph.bearing(lat[0], lon[0], lat[Math.min(n() - 1, 3)], lon[Math.min(n() - 1, 3)]) : 0;
        dep.text = "Head " + compass(b0) + (dep.road.isEmpty() ? "" : " on " + dep.road);
        steps.add(dep);

        int rbEntryStep = -1, rbExits = 0;
        for (int i = 0; i + 1 < p.edges.length; i++) {
            int ein = p.edges[i], eout = p.edges[i + 1];
            int v = g.to[ein];
            boolean inRb = (g.flags[ein] & RoadGraph.ROUNDABOUT) != 0, outRb = (g.flags[eout] & RoadGraph.ROUNDABOUT) != 0;
            double inB = inBearing(g, ein), outB = outBearing(g, eout);
            double d = turn(inB, outB);
            int pt = junction[i];
            double atM = at[pt];
            String road = g.roadName(eout), ref = g.roadRef(eout);
            boolean dirt = (g.flags[eout] & RoadGraph.UNSEALED) != 0 && (g.flags[ein] & RoadGraph.UNSEALED) == 0;

            // ----- roundabouts: one step at the entry with the exit number -----
            if (outRb && !inRb) {
                Step s = step("roundabout", pt, atM, road, ref, dirt);
                rbEntryStep = steps.size();
                rbExits = 0;
                steps.add(s);
                continue;
            }
            if (inRb) {
                int exitsHere = 0;
                for (int k = g.first[v]; k < g.first[v + 1]; k++) if ((g.flags[k] & RoadGraph.ROUNDABOUT) == 0) exitsHere++;
                if (!outRb) {
                    rbExits += Math.max(1, exitsHere > 0 ? 1 : 0);
                    if (rbEntryStep >= 0) {
                        Step s = steps.get(rbEntryStep);
                        s.exit = rbExits;
                        s.road = road; s.ref = ref; s.unsealed = dirt;
                    }
                    rbEntryStep = -1;
                } else if (exitsHere > 0) rbExits++;
                continue;
            }

            // ----- choices at this junction (not counting turning back) -----
            int alts = 0, altEdge = -1;
            double nearestOther = 999;
            for (int k = g.first[v]; k < g.first[v + 1]; k++) {
                if (g.to[k] == g.from[ein] && g.lenDm[k] == g.lenDm[ein]) continue;
                alts++;
                if (k != eout) {
                    double dk = turn(inB, outBearing(g, k));
                    if (Math.abs(dk - d) < Math.abs(nearestOther - d)) { nearestOther = dk; altEdge = k; }
                }
            }
            String inName = g.roadName(ein);
            boolean sameRoad = !road.isEmpty() && road.equals(inName);
            boolean nameChange = !road.isEmpty() && !road.equals(g.roadName(ein));
            int cin = g.cls[ein], cout = g.cls[eout];
            boolean inLink = (g.flags[ein] & RoadGraph.LINK) != 0, outLink = (g.flags[eout] & RoadGraph.LINK) != 0;

            if (cin == 0 && !inLink && outLink) {          // off the motorway
                Step s = step("exit", pt, atM, road, ref, dirt);
                s.mod = d < 0 ? "left" : "right";
                steps.add(s);
                continue;
            }
            if (inLink && !outLink && cout <= 1 && Math.abs(d) < 40) {  // on to a highway
                Step s = step("merge", pt, atM, road, ref, dirt);
                steps.add(s);
                continue;
            }
            if (alts <= 1) {
                // no choice to make: only say something for a road that turns hard into another name
                if (nameChange && Math.abs(d) >= 60) { Step s = step("turn", pt, atM, road, ref, dirt); s.mod = side(d); steps.add(s); }
                continue;
            }
            double ad = Math.abs(d);
            if (ad < 25) {
                // A side road peeling off our road (or a driveway) isn't a fork worth mentioning.
                boolean sideRoad = altEdge >= 0 && sameRoad && !road.equals(g.roadName(altEdge)) && g.cls[eout] <= g.cls[altEdge];
                boolean minorAlt = altEdge >= 0 && g.cls[altEdge] >= 7 && g.cls[eout] < 7;
                if (Math.abs(nearestOther) < 40 && nearestOther != 999 && !sideRoad && !minorAlt) {
                    Step s = step("keep", pt, atM, road, ref, dirt);
                    s.mod = d < nearestOther ? "left" : "right";
                    steps.add(s);
                } else if (nameChange && !road.equals(g.roadName(ein))) {
                    Step s = step("continue", pt, atM, road, ref, dirt);
                    s.mod = "straight";
                    steps.add(s);
                } else if (dirt) {
                    Step s = step("continue", pt, atM, road, ref, true);
                    s.mod = "straight";
                    steps.add(s);
                }
                continue;
            }
            Step s = step(ad > 170 ? "uturn" : "turn", pt, atM, road, ref, dirt);
            s.mod = ad < 55 ? "slight " + side(d) : ad < 130 ? side(d) : ad <= 170 ? "sharp " + side(d) : side(d);
            if (ad < 55 && sameRoad) { s.type = "stay"; s.mod = side(d); }   // the road bends off at a junction
            steps.add(s);
        }

        Step arr = new Step();
        arr.type = "arrive";
        arr.point = n() - 1;
        arr.at = meters;
        // which side of the road the destination is on
        if (n() >= 2) {
            int a = n() - 2, b = n() - 1;
            double cross = (lon[b] - lon[a]) * (double) (destLat - lat[a]) - (lat[b] - lat[a]) * (double) (destLon - lon[a]);
            double off = RoadGraph.dist(lat[b], lon[b], destLat, destLon);
            if (off > 8) arr.mod = cross > 0 ? "left" : "right";
        }
        steps.add(arr);
        for (Step s : steps) words(s);
    }

    private int n() { return lat.length; }

    private static String side(double d) { return d < 0 ? "left" : "right"; }

    private Step step(String type, int pt, double atM, String road, String ref, boolean dirt) {
        Step s = new Step();
        s.type = type; s.point = pt; s.at = atM; s.road = road; s.ref = ref; s.unsealed = dirt;
        return s;
    }

    /** "Turn left onto Smith Street" and its spoken form. */
    private static void words(Step s) {
        String onto = s.road.isEmpty() ? (s.ref.isEmpty() ? "" : " onto the " + s.ref) : " onto " + s.road;
        String t;
        switch (s.type) {
            case "depart": t = s.text; break;
            case "roundabout":
                t = s.exit > 0 ? "At the roundabout, take the " + ordinal(s.exit) + " exit" + onto : "Go through the roundabout" + onto;
                break;
            case "exit": t = "Take the exit on the " + s.mod + (s.road.isEmpty() ? "" : " towards " + s.road); break;
            case "merge": t = "Merge" + onto; break;
            case "keep": t = "Keep " + s.mod + (s.road.isEmpty() ? "" : " on " + s.road); break;
            case "stay": t = "Keep " + s.mod + " to stay on " + s.road; break;
            case "continue": t = "Continue" + onto; break;
            case "uturn": t = "Make a U-turn" + (s.road.isEmpty() ? "" : " on " + s.road); break;
            case "arrive": t = "You have arrived" + (s.mod.isEmpty() ? "" : ". It's on your " + s.mod); break;
            default: t = "Turn " + s.mod + onto;
        }
        if (s.unsealed && !"arrive".equals(s.type)) t += " (unsealed road)";
        s.text = t;
        // Voice: "St" → "Street" etc. so the speech engine doesn't spell it out
        String sp = t.replace(" (unsealed road)", ". Unsealed road ahead");
        sp = sp.replaceAll("\\bSt\\b", "Street").replaceAll("\\bRd\\b", "Road").replaceAll("\\bHwy\\b", "Highway")
                .replaceAll("\\bAve\\b", "Avenue").replaceAll("\\bDr\\b", "Drive").replaceAll("\\bCres\\b", "Crescent");
        s.spoken = sp;
    }

    /** Short distance for screens: "350 m", "1.2 km", "12 km". */
    public static String fmtDist(double m) {
        if (m < 950) return (int) (Math.round(m / 10.0) * 10) + " m";
        if (m < 9950) return String.format(Locale.ROOT, "%.1f km", m / 1000);
        return Math.round(m / 1000) + " km";
    }
}
