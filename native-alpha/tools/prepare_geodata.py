"""Build separate, redistributable Brittany POI and indicative postcode layers.
Sources: Geofabrik OSM public extract (ODbL), API Découpage administratif.
No user locations, account data, or delivery addresses are downloaded.
"""
import argparse, gzip, json, os, re, time, urllib.request, sqlite3, shutil, unicodedata
from pathlib import Path
from collections import defaultdict
import osmium
from shapely.geometry import shape, mapping, Point, Polygon
from shapely.ops import unary_union
from shapely import STRtree, make_valid

DEPTS=("22","29","35","56")
OSM_URL="https://download.geofabrik.de/europe/france/bretagne-latest.osm.pbf"
USER_AGENT="HentMat-geodata-builder/30.0 (Nexyum29/Ma-tourn-e-)"
CATEGORIES={
 "tobacco":"tabac bar tabac presse buraliste", "newsagent":"presse journaux tabac", "convenience":"epicerie alimentation",
 "supermarket":"supermarche alimentation", "bakery":"boulangerie patisserie pain", "butcher":"boucherie charcuterie",
 "pastry":"patisserie boulangerie", "florist":"fleuriste fleurs", "hairdresser":"coiffeur coiffure",
 "beauty":"institut beaute", "pharmacy":"pharmacie", "optician":"opticien", "car_repair":"garage automobile carrosserie",
 "car":"concessionnaire automobile", "fuel":"station service carburant", "restaurant":"restaurant", "fast_food":"restauration rapide",
 "cafe":"cafe bar", "pub":"bar pub", "bar":"bar cafe", "bank":"banque", "post_office":"poste bureau de poste",
 "hardware":"quincaillerie bricolage", "doityourself":"bricolage", "sports":"sport magasin sport",
 "clothes":"vetements mode", "shoes":"chaussures", "furniture":"meubles ameublement", "electronics":"electronique electromenager",
 "department_store":"magasin", "garden_centre":"jardinerie", "hotel":"hotel", "dentist":"dentiste",
 "doctors":"medecin cabinet medical", "nurse":"infirmier cabinet infirmier", "veterinary":"veterinaire",
 "school":"ecole", "kindergarten":"creche", "townhall":"mairie", "industrial":"industrie entreprise",
 "company":"entreprise", "estate_agent":"agence immobiliere", "insurance":"assurance", "accountant":"comptable"
}
def download(url, dest, max_bytes):
    dest=Path(dest)
    if dest.exists() and dest.stat().st_size>100: return
    for attempt in range(3):
        try:
            with urllib.request.urlopen(urllib.request.Request(url,headers={"User-Agent":USER_AGENT}),timeout=75) as response, open(str(dest)+".tmp","wb") as out:
                total=0
                while chunk:=response.read(1024*1024):
                    total+=len(chunk)
                    if total>max_bytes: raise ValueError("Download too large")
                    out.write(chunk)
            os.replace(str(dest)+".tmp",dest)
            return
        except Exception:
            if attempt==2: raise
            time.sleep(3*(attempt+1))
def write_gzip(path, value):
    with open(path,"wb") as raw:
        with gzip.GzipFile(filename="",mode="wb",fileobj=raw,mtime=0) as out:
            out.write(json.dumps(value,ensure_ascii=False,separators=(",",":")).encode())
def valid_geom(g):
    g=make_valid(g)
    return g if g.geom_type in ("Polygon","MultiPolygon") and not g.is_empty else None
def communes(cache):
    records=[]
    for dep in DEPTS:
        p=cache/f"communes-{dep}.geojson"
        download(f"https://geo.api.gouv.fr/departements/{dep}/communes?fields=nom,code,codesPostaux&format=geojson&geometry=contour",p,80_000_000)
        for f in json.loads(p.read_bytes())["features"]:
            a=f["properties"]; codes=tuple(c for c in a.get("codesPostaux",[]) if re.fullmatch(r"\d{5}",c))
            if not codes or not f.get("geometry"): continue
            g=valid_geom(shape(f["geometry"]))
            if g: records.append((g,a["nom"],codes))
    assert len(records)>1000, len(records)
    return records
def postcode_layer(records,out):
    groups=defaultdict(list)
    for g,_,codes in records:
        for code in codes: groups[code].append(g)
    result={}
    for code,geoms in groups.items():
        g=valid_geom(unary_union(geoms))
        if not g: continue
        # Roughly 20 metres; topological simplification at map scale.
        g=valid_geom(g.simplify(.00023,preserve_topology=True))
        if g: result[code]=mapping(g)
    assert len(result)>250 and "29600" in result and {code[:2] for code in result}==set(DEPTS), len(result)
    write_gzip(out/"postal-areas.json.gz",result)
    shutil.copyfile(out/"postal-areas.json.gz",out/"postal-areas.bin")
    print(f"Postcode shapes: {len(result)}")
def poi_index(records,cache,out):
    # Raw OSM-derived data stays in its own distributable database.
    geoms=[r[0] for r in records]; tree=STRtree(geoms)
    rows={}; keys=("shop","amenity","office","craft","tourism","healthcare","industrial","leisure")
    unwanted={"parking","bench","waste_basket","recycling","toilets","bicycle_parking","bus_station","shelter","drinking_water","parking_entrance","playground","pitch","vending_machine"}
    def add(tags,lon,lat,approx):
        if not (-6.0<lon<-0.5 and 46.9<lat<49.2):return
        cats=[tags.get(k) for k in keys if tags.get(k) and tags.get(k) not in unwanted and tags.get(k) not in ("no","yes","vacant","disused")]
        if not cats or tags.get("disused")=="yes" or tags.get("abandoned")=="yes" or tags.get("shop")=="vacant":return
        name=tags.get("name") or tags.get("brand") or tags.get("operator")
        if not name or len(name)>160:return
        address=" ".join(x for x in (tags.get("addr:housenumber"),tags.get("addr:street") or tags.get("addr:place")) if x)
        pc=tags.get("addr:postcode",""); city=tags.get("addr:city","")
        pt=Point(lon,lat)
        hits=[records[int(i)] for i in tree.query(pt,predicate="within")]
        matched=next((h for h in hits if pc in h[2]),None) if pc else (hits[0] if len(hits)==1 else None)
        if not re.fullmatch(r"\d{5}",pc):
            if matched is None or len(matched[2])!=1:return
            pc=matched[2][0]
        if pc[:2] not in DEPTS:return
        if matched:city=matched[1]
        if not city:return
        aliases=" ".join(dict.fromkeys(x for x in (tags.get("brand"),tags.get("operator"),tags.get("official_name"),tags.get("alt_name"),*(CATEGORIES.get(cat,cat.replace("_"," ")) for cat in cats)) if x))
        key=(name.casefold(),pc,round(lon,5),round(lat,5))
        rows[key]=[name,address[:200],pc,city[:120],round(lat,6),round(lon,6),aliases[:350],bool(approx or not (tags.get("addr:housenumber") and tags.get("addr:street")))]
    class Handler(osmium.SimpleHandler):
        def node(self,n):
            if len(n.tags) and n.location.valid() and any(k in n.tags for k in keys):add(n.tags,n.location.lon,n.location.lat,False)
        def way(self,w):
            if not len(w.tags) or not any(k in w.tags for k in keys) or not (w.tags.get("name") or w.tags.get("brand") or w.tags.get("operator")):return
            pts=[(n.lon,n.lat) for n in w.nodes if n.location.valid()]
            if len(pts)<2:return
            if len(pts)>=4 and pts[0]==pts[-1]:
                try:
                    p=Polygon(pts).representative_point();add(w.tags,p.x,p.y,True);return
                except Exception:pass
            x,y=pts[len(pts)//2];add(w.tags,x,y,True)
    p=cache/"bretagne.osm.pbf";download(OSM_URL,p,700_000_000)
    Handler().apply_file(str(p),locations=True,idx="flex_mem")
    assert len(rows)>5000, len(rows)
    write_gzip(out/"osm-poi.json.gz",list(rows.values()))
    sqlite_index(list(rows.values()),out)
    print(f"Named OSM POIs: {len(rows)}")
def normalized(value):
    s="".join(c for c in unicodedata.normalize("NFD",value.lower()) if not unicodedata.category(c).startswith("M"))
    s=re.sub(r"[^a-z0-9]+"," ",s).strip()
    return re.sub(r"\bste\b","sainte",re.sub(r"\bst\b","saint",s))
def sqlite_index(rows,out):
    path=out/"osm-index.sqlite"
    path.unlink(missing_ok=True)
    with sqlite3.connect(path) as db:
        db.execute("CREATE TABLE poi(id INTEGER PRIMARY KEY,name TEXT NOT NULL,address TEXT NOT NULL,code TEXT NOT NULL,city TEXT NOT NULL,lat REAL NOT NULL,lon REAL NOT NULL,aliases TEXT NOT NULL,approximate INTEGER NOT NULL)")
        db.execute("CREATE VIRTUAL TABLE poi_fts USING fts4(terms,tokenize=unicode61)")
        db.executemany("INSERT INTO poi VALUES(?,?,?,?,?,?,?,?,?)",((i,*row) for i,row in enumerate(rows,1)))
        db.executemany("INSERT INTO poi_fts(rowid,terms) VALUES(?,?)",((i,normalized(" ".join((r[0],r[1],r[2],r[3],r[6])))) for i,r in enumerate(rows,1)))
        db.execute("CREATE INDEX poi_code ON poi(code)")
        db.execute("INSERT INTO poi_fts(poi_fts) VALUES('optimize')")
        assert db.execute("PRAGMA integrity_check").fetchone()[0]=="ok"
        print("SQLite indexed rows:",db.execute("SELECT COUNT(*) FROM poi").fetchone()[0])
        print("Décathlon partial name results:",db.execute("SELECT name,city FROM poi_fts JOIN poi ON poi.id=poi_fts.rowid WHERE poi_fts MATCH ? AND code=?",("decath* saint* martin*","29600")).fetchall())
    with open(path,"rb") as src, open(out/"osm-index.bin","wb") as raw, gzip.GzipFile(filename="",fileobj=raw,mode="wb",mtime=0) as compressed:
        shutil.copyfileobj(src,compressed)
    path.unlink()
def main():
    parser=argparse.ArgumentParser()
    parser.add_argument("--cache",required=True,type=Path);parser.add_argument("--out",required=True,type=Path)
    args=parser.parse_args();args.cache.mkdir(parents=True,exist_ok=True);args.out.mkdir(parents=True,exist_ok=True)
    records=communes(args.cache);postcode_layer(records,args.out);poi_index(records,args.cache,args.out)
    (args.out/"geodata-attribution.txt").write_text("OpenStreetMap contributors — ODbL 1.0 (https://www.openstreetmap.org/copyright). Public Bretagne extract: "+OSM_URL+"\nAPI Découpage administratif (https://geo.api.gouv.fr/decoupage-administratif/communes), contours communaux et correspondances postales. Postcode outlines are indicative, not official postal boundaries.\nBuild UTC: "+time.strftime("%Y-%m-%d",time.gmtime())+"\nSeparate open data files and source generator are published with the RC6 release.\n",encoding="utf-8")
if __name__=="__main__":main()
