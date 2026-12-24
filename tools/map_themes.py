#!/usr/bin/env python3
"""Writes the map styles app/src/main/assets/maptheme/game.xml (day) and game-night.xml.

A game-map look: bright green land, teal water, dark grey swamp, light grey town blocks with
white buildings, black roads, white names with a black outline, and the icons from
art/map-icons (cut by tools/map_icons.py). Town and suburb names are drawn by the app in its
own font on top of the map, so they are not in the style.

Usage: python3 tools/map_themes.py
"""
import os

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
OUT = os.path.join(ROOT, 'app', 'src', 'main', 'assets', 'maptheme')

DAY = dict(
    land='#67A63D', outside='#4E7F2E', water='#5F9B97', water_edge='#8FCFC6', river='#5F9B97',
    forest='#4F8F32', park='#7CC04E', swamp='#5B5E5A', scrub='#5E9A38', sand='#C9BC8F', rock='#77796F',
    farm='#79B048', urban='#C9C9CD', commercial='#BDBDC3', industrial='#A3A4A9', building='#F3F3F3',
    building_edge='#9E9EA4', school='#D3CFC4', airport='#C8C8CE', runway='#F7F7F7', road='#111111',
    minor='#2C2C2C', service='#4A4A4A', track='#4E4434', rail='#3A3A3A', border='#2E3A28',
    label='#FFFFFF', halo='#111111', water_label='#E8FFFB', poi_label='#FFFFFF',
)
# Night: the same map, dimmer, so it doesn't light up the car.
NIGHT = dict(
    land='#2F5320', outside='#223D17', water='#264A49', water_edge='#3F7A73', river='#2F5A58',
    forest='#264A1A', park='#3A6526', swamp='#2B2D2B', scrub='#2D4E1D', sand='#5C5641', rock='#3B3C37',
    farm='#38581F', urban='#4A4B52', commercial='#45464D', industrial='#3C3D43', building='#6E6F78',
    building_edge='#56575F', school='#55534E', airport='#4A4A52', runway='#8A8A92', road='#E9E4D8',
    minor='#B9B4A8', service='#8E8A80', track='#7A6A4E', rail='#8A8A8A', border='#9DB58A',
    label='#FFFFFF', halo='#000000', water_label='#BFEDE7', poi_label='#F2F2F2',
)

# icon, OSM key, values, from zoom, size, label?
POIS = [
    ('fuel', 'amenity', 'fuel', 12, 30, True),
    ('hospital', 'amenity', 'hospital', 11, 30, True),
    ('charging', 'amenity', 'charging_station', 13, 26, False),
    ('police', 'amenity', 'police', 13, 26, True),
    ('supermarket', 'shop', 'supermarket', 14, 28, True),
    ('airport', 'aeroway', 'aerodrome', 9, 32, True),
    ('train', 'railway', 'station', 12, 26, True),
    ('busstation', 'amenity', 'bus_station', 14, 24, False),
    ('pharmacy', 'amenity', 'pharmacy', 15, 24, False),
    ('pharmacy', 'shop', 'chemist', 15, 24, False),
    ('clinic', 'amenity', 'clinic|doctors', 15, 24, False),
    ('restaurant', 'amenity', 'restaurant', 16, 24, False),
    ('fastfood', 'amenity', 'fast_food', 16, 24, False),
    ('cafe', 'amenity', 'cafe', 16, 24, False),
    ('pub', 'amenity', 'pub', 16, 24, False),
    ('bar', 'amenity', 'bar|nightclub', 16, 24, False),
    ('bottleshop', 'shop', 'alcohol', 16, 24, False),
    ('bank', 'amenity', 'bank', 16, 24, False),
    ('atm', 'amenity', 'atm', 17, 22, False),
    ('carwash', 'amenity', 'car_wash', 15, 24, False),
    ('mechanic', 'shop', 'car_repair|tyres', 15, 24, False),
    ('parking', 'amenity', 'parking', 17, 22, False),
    ('caravan', 'tourism', 'caravan_site|camp_site', 12, 26, True),
    ('lookout', 'tourism', 'viewpoint', 13, 24, False),
    ('boat', 'leisure', 'slipway', 13, 24, False),
    ('marina', 'leisure', 'marina', 13, 26, False),
    ('fishing', 'leisure', 'fishing', 14, 24, False),
    ('gym', 'leisure', 'fitness_centre', 16, 22, False),
    ('golf', 'leisure', 'golf_course', 13, 26, False),
    ('cinema', 'amenity', 'cinema', 15, 24, False),
    ('library', 'amenity', 'library', 16, 22, False),
    ('clothes', 'shop', 'clothes', 17, 22, False),
    ('hairdresser', 'shop', 'hairdresser', 17, 22, False),
    ('taxi', 'amenity', 'taxi', 17, 22, False),
]


def theme(p):
    poi_rules = []
    for i, (icon, k, v, z, size, label) in enumerate(POIS):
        pr = 40 - i
        sid = 'p%d' % i
        cap = ('\n        <caption k="name" symbol-id="%s" position="below" fill="%s" stroke="%s" stroke-width="2.5" '
               'font-size="11" font-style="bold" text-transform="uppercase" priority="%d" />' % (sid, p['poi_label'], p['halo'], pr - 50)) if label else ''
        poi_rules.append('''    <rule e="any" k="%s" v="%s" zoom-min="%d">
        <symbol id="%s" src="file:icons/%s.png" symbol-width="%d" priority="%d" />%s
    </rule>''' % (k, v, z, sid, icon, size, pr, cap))
    return '''<?xml version="1.0" encoding="UTF-8"?>
<!-- Made by tools/map_themes.py: edit that, not this file. Mapsforge render theme, version 5. -->
<rendertheme xmlns="http://mapsforge.org/renderTheme" xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance"
    xsi:schemaLocation="http://mapsforge.org/renderTheme https://raw.githubusercontent.com/mapsforge/mapsforge/master/resources/renderTheme.xsd"
    version="5" map-background="{land}" map-background-outside="{outside}">

    <!-- land and sea -->
    <rule e="way" k="natural" v="issea|sea"><area fill="{water}" /></rule>
    <rule e="way" k="natural" v="nosea"><area fill="{land}" stroke="{land}" stroke-width="1.0" /></rule>
    <rule e="way" k="natural" v="land"><area fill="{land}" stroke="{land}" stroke-width="0.1" /></rule>

    <rule e="way" k="natural|landuse" v="forest|wood" zoom-min="8"><area fill="{forest}" /></rule>
    <rule e="way" k="natural" v="wetland|marsh|mud|swamp" zoom-min="8"><area fill="{swamp}" /></rule>
    <rule e="way" k="natural" v="scrub|heath|grassland" zoom-min="10"><area fill="{scrub}" /></rule>
    <rule e="way" k="natural" v="sand|beach|desert" zoom-min="9"><area fill="{sand}" /></rule>
    <rule e="way" k="natural" v="bare_rock|rock|scree|stone" zoom-min="10"><area fill="{rock}" /></rule>
    <rule e="way" k="landuse" v="farmland|farm|meadow|orchard|vineyard|plant_nursery" zoom-min="11"><area fill="{farm}" /></rule>

    <!-- towns: light grey blocks -->
    <rule e="way" k="landuse" v="residential" zoom-min="10"><area fill="{urban}" /></rule>
    <rule e="way" k="landuse" v="commercial|retail" zoom-min="10"><area fill="{commercial}" /></rule>
    <rule e="way" k="landuse" v="industrial|railway|garages|construction|brownfield|port" zoom-min="10"><area fill="{industrial}" /></rule>
    <rule e="way" k="amenity" v="school|college|university|hospital" zoom-min="13"><area fill="{school}" /></rule>
    <rule e="way" k="leisure|landuse|tourism" v="park|garden|recreation_ground|village_green|grass|common|golf_course|pitch|playground|nature_reserve|cemetery" zoom-min="11"><area fill="{park}" /></rule>
    <rule e="way" k="aeroway" v="aerodrome|apron" zoom-min="9"><area fill="{airport}" stroke="{road}" stroke-width="0.4" /></rule>

    <!-- water -->
    <rule e="way" k="natural|landuse|waterway|water" v="water|reservoir|basin|riverbank|river|lake|pond|lagoon|dock" closed="yes">
        <area fill="{water}" stroke="{water_edge}" stroke-width="0.4" />
    </rule>
    <rule e="way" k="waterway" v="river|canal" closed="no"><line stroke="{river}" stroke-width="1.8" stroke-linecap="round" /></rule>
    <rule e="way" k="waterway" v="stream|drain|ditch" closed="no" zoom-min="13"><line stroke="{river}" stroke-width="0.6" stroke-linecap="round" /></rule>
    <rule e="way" k="natural" v="coastline" zoom-min="5"><line stroke="{water_edge}" stroke-width="0.8" /></rule>

    <!-- buildings -->
    <rule e="way" k="building" v="*" zoom-min="15"><area fill="{building}" stroke="{building_edge}" stroke-width="0.25" /></rule>

    <!-- state border -->
    <rule e="way" k="admin_level" v="4" zoom-min="5"><line stroke="{border}" stroke-width="1.0" stroke-dasharray="12,6" stroke-linecap="butt" /></rule>

    <!-- runways: white with a black edge -->
    <rule e="way" k="aeroway" v="runway" closed="no" zoom-min="10">
        <line stroke="{road}" stroke-width="4.2" stroke-linecap="butt" />
        <line stroke="{runway}" stroke-width="3.4" stroke-linecap="butt" />
    </rule>
    <rule e="way" k="aeroway" v="taxiway" closed="no" zoom-min="12"><line stroke="{runway}" stroke-width="1.2" stroke-linecap="butt" /></rule>

    <!-- railways -->
    <rule e="way" k="railway" v="rail" zoom-min="8"><line stroke="{rail}" stroke-width="0.9" stroke-dasharray="10,5" stroke-linecap="butt" /></rule>

    <!-- roads: black, bigger roads thicker -->
    <rule e="way" k="area" v="~|no|false">
        <rule e="way" k="highway" v="track" zoom-min="12"><line stroke="{track}" stroke-width="0.7" stroke-dasharray="9,5" stroke-linecap="butt" /></rule>
        <rule e="way" k="highway" v="path|footway|cycleway|bridleway|steps|pedestrian" zoom-min="16"><line stroke="{track}" stroke-width="0.45" stroke-dasharray="4,4" stroke-linecap="butt" /></rule>
        <rule e="way" k="highway" v="service" zoom-min="14"><line stroke="{service}" stroke-width="0.7" /></rule>
        <rule e="way" k="highway" v="residential|unclassified|road|living_street" zoom-min="11"><line stroke="{minor}" stroke-width="1.15" /></rule>
        <rule e="way" k="highway" v="tertiary|tertiary_link" zoom-min="10"><line stroke="{road}" stroke-width="1.5" /></rule>
        <rule e="way" k="highway" v="secondary|secondary_link" zoom-min="9"><line stroke="{road}" stroke-width="1.8" /></rule>
        <rule e="way" k="highway" v="primary|primary_link" zoom-min="6"><line stroke="{road}" stroke-width="2.1" /></rule>
        <rule e="way" k="highway" v="trunk|trunk_link"><line stroke="{road}" stroke-width="2.4" /></rule>
        <rule e="way" k="highway" v="motorway|motorway_link"><line stroke="{road}" stroke-width="2.7" /></rule>
    </rule>

    <!-- street names: white capitals with a black edge -->
    <rule e="way" k="highway" v="motorway|trunk|primary" zoom-min="13">
        <pathText k="name" fill="{label}" stroke="{halo}" stroke-width="3.2" font-size="13" font-style="bold" text-transform="uppercase" priority="-3" />
    </rule>
    <rule e="way" k="highway" v="motorway|trunk|primary" zoom-min="9" zoom-max="12">
        <pathText k="ref" fill="{label}" stroke="{halo}" stroke-width="3.2" font-size="12" font-style="bold" priority="-3" />
    </rule>
    <rule e="way" k="highway" v="secondary|tertiary" zoom-min="14">
        <pathText k="name" fill="{label}" stroke="{halo}" stroke-width="3.0" font-size="12" font-style="bold" text-transform="uppercase" priority="-5" />
    </rule>
    <rule e="way" k="highway" v="residential|unclassified|road|living_street" zoom-min="16">
        <pathText k="name" fill="{label}" stroke="{halo}" stroke-width="2.8" font-size="11" font-style="bold" text-transform="uppercase" priority="-7" />
    </rule>
    <rule e="way" k="waterway" v="river|canal" zoom-min="12">
        <pathText k="name" fill="{water_label}" stroke="{halo}" stroke-width="2.6" font-size="11" font-style="bold" text-transform="uppercase" priority="-9" />
    </rule>

    <!-- places to stop: icons from art/map-icons -->
%s
</rendertheme>
'''.format(**p) % '\n'.join(poi_rules)


def main():
    os.makedirs(OUT, exist_ok=True)
    for name, pal in (('game.xml', DAY), ('game-night.xml', NIGHT)):
        with open(os.path.join(OUT, name), 'w') as f:
            f.write(theme(pal))
    print('wrote game.xml, game-night.xml')


if __name__ == '__main__':
    main()
