#!/usr/bin/env python3
"""Sea for the map writer. Mapsforge draws the sea from two made-up OSM files merged into the data:
a rectangle tagged natural=sea over the whole map, and the land polygons (from osmdata.openstreetmap.de,
cut to the map's box with ogr2ogr and saved as GeoJSON) tagged natural=nosea on top of it.

Usage: land_osm.py <land.geojson> <west,south,east,north> <land.osm> <sea.osm>
"""
import json
import sys


class Writer:
    def __init__(self, path, first_id):
        self.f = open(path, 'w', encoding='utf-8')
        self.f.write("<?xml version='1.0' encoding='UTF-8'?>\n<osm version='0.6' upload='false' generator='camryhu'>\n")
        self.next = first_id
        self.nodes, self.ways, self.rels = [], [], []

    def ring(self, coords):
        ids = []
        for lon, lat in coords[:-1] if coords[0] == coords[-1] else coords:
            self.next -= 1
            self.nodes.append("  <node id='%d' version='1' timestamp='2000-01-01T00:00:00Z' lat='%.7f' lon='%.7f'/>\n" % (self.next, lat, lon))
            ids.append(self.next)
        ids.append(ids[0])
        self.next -= 1
        return self.next, ids

    def polygon(self, rings, tags):
        if len(rings[0]) < 4:
            return
        wid, nds = self.ring(rings[0])
        if len(rings) == 1:
            self.way(wid, nds, tags)
            return
        self.way(wid, nds, {})
        members = [("outer", wid)]
        for r in rings[1:]:
            if len(r) >= 4:
                iid, inds = self.ring(r)
                self.way(iid, inds, {})
                members.append(("inner", iid))
        self.next -= 1
        t = dict(tags, type='multipolygon')
        self.rels.append("  <relation id='%d' version='1' timestamp='2000-01-01T00:00:00Z'>\n%s%s  </relation>\n" % (
            self.next, ''.join("    <member type='way' ref='%d' role='%s'/>\n" % (i, r) for r, i in members),
            ''.join("    <tag k='%s' v='%s'/>\n" % kv for kv in t.items())))

    def way(self, wid, nds, tags):
        self.ways.append("  <way id='%d' version='1' timestamp='2000-01-01T00:00:00Z'>\n%s%s  </way>\n" % (
            wid, ''.join("    <nd ref='%d'/>\n" % n for n in nds),
            ''.join("    <tag k='%s' v='%s'/>\n" % kv for kv in tags.items())))

    def close(self):
        # osmosis wants nodes, then ways, then relations, each sorted by id
        for part in (self.nodes, self.ways, self.rels):
            part.sort(key=lambda s: int(s.split("id='")[1].split("'")[0]))
            self.f.writelines(part)
        self.f.write('</osm>\n')
        self.f.close()


def main(geojson, box, land_out, sea_out):
    w, s, e, n = [float(v) for v in box.split(',')]
    land = Writer(land_out, -10_000_000_000)
    tags = {'natural': 'nosea', 'layer': '-5'}
    count = 0
    for feat in json.load(open(geojson, encoding='utf-8'))['features']:
        g = feat.get('geometry') or {}
        polys = [g['coordinates']] if g.get('type') == 'Polygon' else g.get('coordinates', []) if g.get('type') == 'MultiPolygon' else []
        for p in polys:
            land.polygon(p, tags)
            count += 1
    land.close()
    sea = Writer(sea_out, -20_000_000_000)
    sea.polygon([[(w, s), (e, s), (e, n), (w, n), (w, s)]], {'natural': 'sea', 'layer': '-5'})
    sea.close()
    print('land polygons:', count)


if __name__ == '__main__':
    main(*sys.argv[1:5])
