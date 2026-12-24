#!/usr/bin/env python3
"""
Builds the offline navigation data from an OpenStreetMap extract (.osm.pbf):

  <out>/route.bin    the road network for routing (format below)
  <out>/search.tsv.gz places, streets, addresses and stops to search for

Usage: python3 tools/navmap/build_nav.py <extract.osm.pbf> <out dir>
Needs: pip install osmium

The map picture itself (.map) is made separately with osmosis + mapsforge-map-writer;
see .github/workflows/maps.yml.

route.bin (little-endian):
  magic "CHR2", int32 version=2
  int32 N nodes, int32 E edges, int32 G geometry points, int32 S names
  N x int32 lat*1e6, N x int32 lon*1e6
  (N+1) x int32 first edge of each node (edges sorted by from-node)
  E x int32 to-node
  E x int32 length in decimetres
  E x int32 travel time in deciseconds
  E x int32 name index (-1 none)
  E x int32 first geometry point (points between the two nodes, in driving order)
  E x int16 number of geometry points
  E x int8  road class (0 motorway .. 9 track/other, see CLASSES)
  E x int8  flags: 1 roundabout, 2 unsealed, 4 link (ramp), 8 toll, 16 tunnel, 32 bridge
  G x int32 lat*1e6, G x int32 lon*1e6
  S names: int32 byte length + UTF-8 bytes each
"""
import gzip
import math
import os
import struct
import sys

import osmium

CLASSES = ['motorway', 'trunk', 'primary', 'secondary', 'tertiary', 'unclassified',
           'residential', 'service', 'living_street', 'other']
CLASS_OF = {
    'motorway': 0, 'motorway_link': 0, 'trunk': 1, 'trunk_link': 1, 'primary': 2, 'primary_link': 2,
    'secondary': 3, 'secondary_link': 3, 'tertiary': 4, 'tertiary_link': 4,
    'unclassified': 5, 'road': 5, 'residential': 6, 'service': 7, 'living_street': 8,
}
# km/h when the road has no speed limit tag (Northern Territory roads are fast)
DEFAULT_KMH = {'motorway': 110, 'trunk': 110, 'primary': 100, 'secondary': 90, 'tertiary': 80,
               'unclassified': 70, 'road': 50, 'residential': 45, 'service': 20, 'living_street': 15}
LINK_KMH = 60
UNSEALED = {'unpaved', 'gravel', 'dirt', 'ground', 'earth', 'sand', 'fine_gravel', 'compacted', 'grass', 'mud', 'clay', 'pebblestone', 'rock'}
NO_ACCESS = {'no', 'private', 'agricultural', 'forestry', 'emergency', 'military', 'restricted'}

PLACE_KINDS = {'city', 'town', 'village', 'suburb', 'hamlet', 'locality', 'neighbourhood', 'quarter', 'isolated_dwelling'}
POI = {
    ('amenity', 'fuel'): 'fuel', ('amenity', 'charging_station'): 'charging', ('amenity', 'hospital'): 'hospital',
    ('amenity', 'clinic'): 'clinic', ('amenity', 'police'): 'police', ('amenity', 'pharmacy'): 'pharmacy',
    ('amenity', 'cafe'): 'cafe', ('amenity', 'restaurant'): 'restaurant', ('amenity', 'fast_food'): 'fast food',
    ('amenity', 'pub'): 'pub', ('amenity', 'bank'): 'bank', ('amenity', 'atm'): 'atm',
    ('amenity', 'toilets'): 'toilets', ('amenity', 'school'): 'school', ('amenity', 'post_office'): 'post office',
    ('amenity', 'car_wash'): 'car wash', ('amenity', 'library'): 'library', ('amenity', 'cinema'): 'cinema',
    ('amenity', 'place_of_worship'): 'church', ('amenity', 'marketplace'): 'market',
    ('shop', 'supermarket'): 'supermarket', ('shop', 'convenience'): 'shop', ('shop', 'car_repair'): 'mechanic',
    ('shop', 'tyres'): 'tyres', ('shop', 'mall'): 'shopping centre', ('shop', 'department_store'): 'shop',
    ('shop', 'hardware'): 'hardware', ('shop', 'alcohol'): 'bottle shop', ('shop', 'bakery'): 'bakery',
    ('tourism', 'hotel'): 'hotel', ('tourism', 'motel'): 'motel', ('tourism', 'camp_site'): 'camping',
    ('tourism', 'caravan_site'): 'caravan park', ('tourism', 'attraction'): 'attraction', ('tourism', 'museum'): 'museum',
    ('tourism', 'viewpoint'): 'lookout', ('tourism', 'information'): 'information', ('tourism', 'zoo'): 'zoo',
    ('highway', 'rest_area'): 'rest area', ('aeroway', 'aerodrome'): 'airport', ('leisure', 'park'): 'park',
    ('leisure', 'swimming_pool'): 'pool', ('leisure', 'sports_centre'): 'sports centre', ('natural', 'beach'): 'beach',
    ('natural', 'peak'): 'peak', ('waterway', 'waterfall'): 'waterfall', ('natural', 'spring'): 'spring',
}


def routable(t):
    hw = t.get('highway')
    if hw not in CLASS_OF:
        return None
    if t.get('area') == 'yes':
        return None
    for k in ('access', 'motor_vehicle', 'motorcar', 'vehicle'):
        v = t.get(k)
        if v in NO_ACCESS:
            # "motor_vehicle=yes" etc. below can still open it up
            if not any(t.get(k2) in ('yes', 'designated', 'permissive', 'destination') for k2 in ('motorcar', 'motor_vehicle')):
                return None
    if t.get('service') in ('parking_aisle', 'drive-through', 'emergency_access'):
        return None
    return hw


def speed_kmh(t, hw):
    m = t.get('maxspeed', '')
    v = None
    if m:
        if m.isdigit():
            v = int(m)
        elif m.endswith(' mph') and m[:-4].isdigit():
            v = int(int(m[:-4]) * 1.609)
        elif m in ('AU:urban', 'urban'):
            v = 50
        elif m in ('AU:rural', 'rural'):
            v = 100
        elif m == 'none':
            v = 130
    if v is None:
        v = LINK_KMH if hw.endswith('_link') else DEFAULT_KMH.get(hw, 40)
    # You rarely drive at the limit: a little under it, more so in towns
    v = v * (0.92 if v >= 80 else 0.8)
    return max(5.0, v)


def flags_of(t, hw):
    f = 0
    if t.get('junction') in ('roundabout', 'circular'):
        f |= 1
    if t.get('surface') in UNSEALED or t.get('tracktype') in ('grade2', 'grade3', 'grade4', 'grade5'):
        f |= 2
    if hw.endswith('_link'):
        f |= 4
    if t.get('toll') == 'yes':
        f |= 8
    if t.get('tunnel') in ('yes', 'building_passage'):
        f |= 16
    if t.get('bridge') == 'yes':
        f |= 32
    return f


def oneway(t, hw):
    o = t.get('oneway')
    if o in ('yes', 'true', '1'):
        return 1
    if o == '-1' or o == 'reverse':
        return -1
    if o == 'no':
        return 0
    if t.get('junction') in ('roundabout', 'circular') or hw in ('motorway', 'motorway_link'):
        return 1
    return 0


def hav(lat1, lon1, lat2, lon2):
    r = 6371008.8
    p1, p2 = math.radians(lat1), math.radians(lat2)
    a = math.sin((p2 - p1) / 2) ** 2 + math.cos(p1) * math.cos(p2) * math.sin(math.radians(lon2 - lon1) / 2) ** 2
    return 2 * r * math.asin(min(1.0, math.sqrt(a)))


class Count(osmium.SimpleHandler):
    """Pass 1: how many routable ways use each node (2+ = junction)."""
    def __init__(self):
        super().__init__()
        self.use = {}

    def way(self, w):
        if not routable(w.tags):
            return
        refs = [n.ref for n in w.nodes]
        if len(refs) < 2:
            return
        for i, r in enumerate(refs):
            inc = 2 if i == 0 or i == len(refs) - 1 else 1  # way ends are always graph nodes
            self.use[r] = self.use.get(r, 0) + inc


class Build(osmium.SimpleHandler):
    def __init__(self, use):
        super().__init__()
        self.use = use
        self.node_id = {}       # osm id -> graph index
        self.lat, self.lon = [], []
        self.edges = []         # (from, to, dm, ds, name, geom list, cls, flags)
        self.names = {}
        self.name_list = []
        self.places = []        # (kind, name, lat, lon)
        self.pois = []          # (kind, name, lat, lon)
        self.addrs = []         # (housenumber street, lat, lon)
        self.street_pts = {}    # name -> list of (lat, lon, length)

    def nid(self, ref, loc):
        i = self.node_id.get(ref)
        if i is None:
            i = len(self.lat)
            self.node_id[ref] = i
            self.lat.append(loc.lat)
            self.lon.append(loc.lon)
        return i

    def name_idx(self, n):
        if not n:
            return -1
        i = self.names.get(n)
        if i is None:
            i = len(self.name_list)
            self.names[n] = i
            self.name_list.append(n)
        return i

    def node(self, n):
        t = n.tags
        if not len(t):
            return
        name = t.get('name')
        pl = t.get('place')
        if pl in PLACE_KINDS and name:
            self.places.append((pl, name, n.location.lat, n.location.lon))
            return
        self.poi(t, n.location.lat, n.location.lon)

    def poi(self, t, lat, lon):
        for (k, v), kind in POI.items():
            if t.get(k) == v:
                name = t.get('name') or t.get('brand') or ''
                if name or kind in ('fuel', 'toilets', 'rest area', 'charging', 'lookout', 'camping', 'atm'):
                    self.pois.append((kind, name, lat, lon))
                break
        hn, st = t.get('addr:housenumber'), t.get('addr:street')
        if hn and st:
            self.addrs.append((hn + ' ' + st, lat, lon))

    def area(self, a):
        # Shops, stops and addresses drawn as outlines: use the middle of the outline.
        t = a.tags
        if not any(k in t for k in ('amenity', 'shop', 'tourism', 'addr:housenumber', 'leisure', 'aeroway', 'natural')):
            return
        try:
            ring = next(iter(a.outer_rings()))
            pts = [(n.lat, n.lon) for n in ring]
        except Exception:
            return
        if not pts:
            return
        lat = sum(p[0] for p in pts) / len(pts)
        lon = sum(p[1] for p in pts) / len(pts)
        if t.get('place') in PLACE_KINDS and t.get('name'):
            self.places.append((t.get('place'), t.get('name'), lat, lon))
            return
        self.poi(t, lat, lon)

    def way(self, w):
        t = w.tags
        hw = routable(t)
        if not hw:
            return
        try:
            nodes = [(n.ref, n.location) for n in w.nodes if n.location.valid()]
        except Exception:
            return
        if len(nodes) < 2:
            return
        name = t.get('name') or ''
        ref = t.get('ref') or ''
        label = name if name else ref
        if name and ref:
            label = name + '\u0001' + ref  # both kept; the app shows the name and says the number
        ni = self.name_idx(label)
        cls = CLASS_OF[hw]
        fl = flags_of(t, hw)
        kmh = speed_kmh(t, hw)
        if fl & 2:
            kmh = min(kmh, 70) * 0.85   # unsealed: slower, and avoided when there's a sealed way
        ow = oneway(t, hw)
        # split the way at graph nodes
        seg_start = 0
        total_len = 0.0
        for i in range(1, len(nodes)):
            ref_i = nodes[i][0]
            if i == len(nodes) - 1 or self.use.get(ref_i, 0) >= 2:
                part = nodes[seg_start:i + 1]
                d = 0.0
                for j in range(1, len(part)):
                    d += hav(part[j - 1][1].lat, part[j - 1][1].lon, part[j][1].lat, part[j][1].lon)
                total_len += d
                if d > 0.05:
                    a = self.nid(part[0][0], part[0][1])
                    b = self.nid(part[-1][0], part[-1][1])
                    geom = [(p[1].lat, p[1].lon) for p in part[1:-1]]
                    ds = int(round(d / (kmh / 3.6) * 10))
                    dm = int(round(d * 10))
                    if ow >= 0:
                        self.edges.append((a, b, dm, ds, ni, geom, cls, fl))
                    if ow <= 0:
                        self.edges.append((b, a, dm, ds, ni, geom[::-1], cls, fl))
                seg_start = i
        if name and cls >= 2:
            mid = nodes[len(nodes) // 2][1]
            self.street_pts.setdefault(name, []).append((mid.lat, mid.lon, total_len))


def write_graph(b, path):
    n = len(b.lat)
    edges = sorted(b.edges, key=lambda e: e[0])
    first = [0] * (n + 1)
    for e in edges:
        first[e[0] + 1] += 1
    for i in range(n):
        first[i + 1] += first[i]
    geo_lat, geo_lon, geo_first, geo_cnt = [], [], [], []
    for e in edges:
        geo_first.append(len(geo_lat))
        geo_cnt.append(min(len(e[5]), 32767))
        for (la, lo) in e[5][:32767]:
            geo_lat.append(int(round(la * 1e6)))
            geo_lon.append(int(round(lo * 1e6)))
    E, G, S = len(edges), len(geo_lat), len(b.name_list)
    with open(path, 'wb') as f:
        f.write(b'CHR2' + struct.pack('<5i', 2, n, E, G, S))
        f.write(struct.pack('<%di' % n, *[int(round(x * 1e6)) for x in b.lat]))
        f.write(struct.pack('<%di' % n, *[int(round(x * 1e6)) for x in b.lon]))
        f.write(struct.pack('<%di' % (n + 1), *first))
        f.write(struct.pack('<%di' % E, *[e[1] for e in edges]))
        f.write(struct.pack('<%di' % E, *[e[2] for e in edges]))
        f.write(struct.pack('<%di' % E, *[e[3] for e in edges]))
        f.write(struct.pack('<%di' % E, *[e[4] for e in edges]))
        f.write(struct.pack('<%di' % E, *geo_first))
        f.write(struct.pack('<%dh' % E, *geo_cnt))
        f.write(struct.pack('<%db' % E, *[e[6] for e in edges]))
        f.write(struct.pack('<%db' % E, *[e[7] for e in edges]))
        f.write(struct.pack('<%di' % G, *geo_lat))
        f.write(struct.pack('<%di' % G, *geo_lon))
        for s in b.name_list:
            bs = s.encode('utf-8')
            f.write(struct.pack('<i', len(bs)) + bs)
    return n, E, G, S


def nearest_place(places_grid, lat, lon):
    """The closest town or suburb (for 'Smith Street, Nightcliff')."""
    best, bd = '', 1e18
    gx, gy = int(lon * 10), int(lat * 10)
    for dx in range(-3, 4):
        for dy in range(-3, 4):
            for (name, plat, plon, w) in places_grid.get((gx + dx, gy + dy), ()):
                d = ((plat - lat) ** 2 + ((plon - lon) * math.cos(math.radians(lat))) ** 2) * w
                if d < bd:
                    bd, best = d, name
    return best


def write_search(b, path):
    rank = {'city': 0, 'town': 1, 'suburb': 2, 'village': 3, 'quarter': 4, 'neighbourhood': 4,
            'hamlet': 5, 'locality': 6, 'isolated_dwelling': 7}
    grid = {}
    for kind, name, lat, lon in b.places:
        if kind in ('city', 'town', 'suburb', 'village', 'hamlet', 'locality', 'neighbourhood', 'quarter'):
            w = {'suburb': 0.6, 'neighbourhood': 0.8, 'quarter': 0.8}.get(kind, 1.0)
            grid.setdefault((int(lon * 10), int(lat * 10)), []).append((name, lat, lon, w))
    rows = []
    for kind, name, lat, lon in b.places:
        rows.append(('p', rank.get(kind, 8), name, kind, lat, lon))
    for name, pts in b.street_pts.items():
        # one entry per stretch of town (same name in two towns = two entries)
        seen = {}
        for lat, lon, ln in pts:
            near = nearest_place(grid, lat, lon)
            if near not in seen or ln > seen[near][2]:
                seen[near] = (lat, lon, ln)
        for near, (lat, lon, ln) in seen.items():
            rows.append(('s', 9, name, near, lat, lon))
    for kind, name, lat, lon in b.pois:
        rows.append(('i', 10, name, kind + '\t' + nearest_place(grid, lat, lon), lat, lon))
    seen_a = set()
    for text, lat, lon in b.addrs:
        key = (text, round(lat, 4), round(lon, 4))
        if key in seen_a:
            continue
        seen_a.add(key)
        rows.append(('a', 11, text, nearest_place(grid, lat, lon), lat, lon))
    with gzip.open(path, 'wt', encoding='utf-8', compresslevel=9) as f:
        for typ, r, name, extra, lat, lon in rows:
            clean = lambda s: s.replace('\t', ' ').replace('\n', ' ')
            if typ == 'i':
                kind, near = extra.split('\t')
                f.write('%s\t%s\t%s\t%s\t%.6f\t%.6f\n' % (typ, clean(name), kind, clean(near), lat, lon))
            else:
                f.write('%s\t%s\t%s\t%s\t%.6f\t%.6f\n' % (typ, clean(name), clean(extra), r, lat, lon))
    return len(rows)


def main():
    src, out = sys.argv[1], sys.argv[2]
    os.makedirs(out, exist_ok=True)
    c = Count()
    c.apply_file(src)
    b = Build(c.use)
    b.apply_file(src, locations=True, idx='flex_mem')
    n, e, g, s = write_graph(b, os.path.join(out, 'route.bin'))
    rows = write_search(b, os.path.join(out, 'search.tsv.gz'))
    print('graph: %d nodes, %d edges, %d shape points, %d names; search: %d entries' % (n, e, g, s, rows))
    for f in ('route.bin', 'search.tsv.gz'):
        print(f, os.path.getsize(os.path.join(out, f)) // 1024, 'KB')


if __name__ == '__main__':
    main()
