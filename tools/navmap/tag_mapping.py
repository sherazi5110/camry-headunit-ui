#!/usr/bin/env python3
"""Makes the tag mapping for the map writer: Mapsforge's own tag-mapping.xml (taken out of the
map-writer jar) plus the things the app's map style draws that it leaves out, and main roads
from further out.

Usage: tag_mapping.py <mapwriter.jar or tag-mapping.xml> <out.xml>
"""
import re
import sys
import zipfile

# (key, value, zoom-appear) for points of interest the style draws
POIS = [
    ('shop', 'chemist', 15), ('amenity', 'clinic', 15), ('amenity', 'doctors', 15), ('amenity', 'nightclub', 16),
    ('shop', 'alcohol', 15), ('amenity', 'car_wash', 15), ('shop', 'car_repair', 15), ('shop', 'tyres', 15),
    ('tourism', 'caravan_site', 12), ('tourism', 'camp_site', 12), ('leisure', 'marina', 13),
    ('leisure', 'fishing', 14), ('leisure', 'fitness_centre', 16), ('shop', 'clothes', 16), ('amenity', 'taxi', 16),
    ('leisure', 'slipway', 13), ('amenity', 'bus_station', 14), ('railway', 'station', 12),
    ('amenity', 'police', 13), ('amenity', 'hospital', 11), ('amenity', 'fuel', 10), ('shop', 'supermarket', 13),
    ('aeroway', 'aerodrome', 9), ('amenity', 'charging_station', 12), ('tourism', 'viewpoint', 13),
]
# (key, value, zoom-appear) for areas and lines
WAYS = [
    ('natural', 'sand', 10), ('natural', 'bare_rock', 10), ('natural', 'mud', 10), ('natural', 'desert', 9),
    ('landuse', 'farm', 11), ('landuse', 'plant_nursery', 12), ('landuse', 'garages', 13), ('landuse', 'port', 11),
    ('leisure', 'marina', 13), ('tourism', 'caravan_site', 12), ('tourism', 'camp_site', 12),
    ('amenity', 'clinic', 14), ('amenity', 'school', 13), ('amenity', 'college', 13), ('amenity', 'university', 13),
    ('aeroway', 'apron', 11), ('landuse', 'brownfield', 12), ('landuse', 'construction', 12),
]
# main roads show from further out than Mapsforge's defaults: the outback is mostly empty
ZOOMS = {('highway', 'trunk'): 5, ('highway', 'trunk_link'): 9, ('highway', 'motorway'): 5,
         ('highway', 'primary'): 6, ('highway', 'primary_link'): 9, ('highway', 'secondary'): 8,
         ('highway', 'tertiary'): 9, ('highway', 'unclassified'): 10, ('highway', 'track'): 11,
         ('natural', 'water'): 7, ('waterway', 'river'): 7, ('natural', 'wetland'): 8,
         ('aeroway', 'runway'): 10}


def main(src, out):
    if src.endswith('.jar'):
        with zipfile.ZipFile(src) as z:
            xml = z.read('tag-mapping.xml').decode('utf-8')
    else:
        xml = open(src, encoding='utf-8').read()
    have = set(re.findall(r'<osm-tag[^>]*?key=["\']([^"\']+)["\'][^>]*?value=["\']([^"\']+)["\']', xml))
    # which section each existing tag is in, so the same tag can be added to the other one
    pois_part = xml[:xml.find('<ways>')] if '<ways>' in xml else xml
    in_pois = set(re.findall(r'<osm-tag[^>]*?key=["\']([^"\']+)["\'][^>]*?value=["\']([^"\']+)["\']', pois_part))
    in_ways = have - in_pois

    def zoom_fix(m):
        tag = m.group(0)
        k = re.search(r'key=["\']([^"\']+)', tag).group(1)
        v = re.search(r'value=["\']([^"\']+)', tag).group(1)
        z = ZOOMS.get((k, v))
        return re.sub(r'zoom-appear=["\']\d+["\']', 'zoom-appear="%d"' % z, tag) if z is not None else tag

    xml = re.sub(r'<osm-tag[^>]*/>', zoom_fix, xml)
    add_p = ['        <osm-tag key="%s" value="%s" zoom-appear="%d"/>' % t for t in POIS if (t[0], t[1]) not in in_pois]
    add_w = ['        <osm-tag key="%s" value="%s" zoom-appear="%d"/>' % t for t in WAYS
             if (t[0], t[1]) not in in_ways and (t[0], t[1]) not in in_pois]
    block = ''
    if add_p:
        block += '\n    <!-- added for the CamryHU map style -->\n    <pois>\n' + '\n'.join(add_p) + '\n    </pois>\n'
    if add_w:
        block += '    <ways>\n' + '\n'.join(add_w) + '\n    </ways>\n'
    xml = xml.replace('</tag-mapping>', block + '</tag-mapping>')
    with open(out, 'w', encoding='utf-8') as f:
        f.write(xml)
    print('tag mapping: +%d pois, +%d ways' % (len(add_p), len(add_w)))


if __name__ == '__main__':
    main(sys.argv[1], sys.argv[2])
