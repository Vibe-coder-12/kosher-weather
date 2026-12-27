"""Makes app/src/main/assets/places.z from GeoNames data (the PyPI package geonamescache, CC BY 4.0).
   make_places.py <cities1000.json> <out>
Lines, biggest places first: id, name, region or state, country, latitude, longitude, time zone, population,
then every name it can be found by, between | marks."""
import gzip, json, re, sys, unicodedata
cities = json.load(open(sys.argv[1], encoding="utf-8"))
UK = {"ENG": "England", "SCT": "Scotland", "WLS": "Wales", "NIR": "Northern Ireland"}
def fold(s):
    """As typed in a search: small letters, no accents, no apostrophes, hyphens as spaces (Places.fold in the app does the same)."""
    s = "".join(c for c in unicodedata.normalize("NFD", s) if not unicodedata.combining(c)).lower()
    s = re.sub(r"[\u2018\u2019\u02bb\u02bc'`\"\u05f3\u05f4.]", "", s)
    return " ".join(re.sub(r"[-\u2013\u05be,/|]", " ", s).split())
# Names as they are said, where GeoNames has another spelling
RENAME = {284375: "Beitar Illit", 295432: "Beit Shemesh", 8199378: "Modiin Illit", 293100: "Tzfat (Safed)", 8428480: "Elad"}
EXTRA = {281184: ["yerushalayim", "yerushalaim", "ירושלים"], 293100: ["tzfat", "tsfas", "tzfas", "safed", "צפת"], 295514: ["bnei berak", "בני ברק"],
         5128581: ["nyc"], 5110302: ["bklyn"], 5109790: ["boro park"], 5123533: ["kiryas yoel"], 295432: ["bet shemesh"], 284375: ["beitar", "beitar ilit"], 8199378: ["modiin illit", "kiryat sefer", "kiryas sefer"]}
LEFT_OUT = {281184: ["ariel"]}
out = []
for c in cities.values():
    cc, a1 = c["countrycode"], c["admin1code"]
    region = a1 if cc in ("US", "PS") else UK.get(a1, "") if cc == "GB" else ""
    gid = c["geonameid"]
    name = RENAME.get(gid, c["name"])
    keys = [fold(name)]
    keys += [k for k in EXTRA.get(gid, []) if k not in keys]
    for n in c["alternatenames"]:
        hebrew = re.fullmatch(r"[\u05d0-\u05ea\u05f3\u05f4\"' \-\u2013\u05be]+", n)
        latin = re.fullmatch(r"[A-Za-z\u00c0-\u024f' \-.]+", n) and cc in ("IL", "PS")
        # city codes such as LON are no use here
        if fold(n) in LEFT_OUT.get(gid, []):
            continue
        if (hebrew or latin) and not (len(n) <= 4 and n.isupper()) and fold(n) not in keys:
            keys.append(fold(n))
    out.append((c["population"], "\t".join([str(gid), name, region, cc, "%.3f" % c["latitude"], "%.3f" % c["longitude"], c["timezone"], str(c["population"]), "|" + "|".join(keys) + "|"])))
out.sort(key=lambda x: -x[0])
data = ("\n".join(l for _, l in out) + "\n").encode()
with open(sys.argv[2], "wb") as f:
    with gzip.GzipFile(fileobj=f, mode="wb", mtime=0, compresslevel=9) as z:
        z.write(data)
print(len(out), "places", len(data), "bytes")
