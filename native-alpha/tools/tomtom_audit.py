"""Private-key-free source. Only public geographic points are sent.
No route geometry, search data, secret, authenticating URL or raw HTTP error is logged.
Audit evaluates service estimates rather than actual driven durations.
"""
import json, os, math, statistics, time, urllib.request, urllib.parse, urllib.error, itertools, random, threading, unicodedata
from concurrent.futures import ThreadPoolExecutor

KEY=os.environ.get("TOMTOM_API_KEY","").strip()
if not KEY:
    raise SystemExit("Missing TOMTOM_API_KEY repository secret")
UA={"User-Agent":"HentMat-API-validation/1.0","Accept":"application/json"}
lock=threading.Lock()
last={}
blocked=set()
def fetch(host,path,params=(),body=None,headers=None,service=None,pace=.34):
    # Separate polite bounds for unrelated services. Stop on quota/auth errors.
    group=service or host
    with lock:
        if group in blocked: return None,"blocked"
        wait=last.get(group,0)+pace-time.monotonic()
        if wait>0: time.sleep(wait)
        last[group]=time.monotonic()
    url="https://"+host+path
    if params: url+="?"+urllib.parse.urlencode(params,doseq=True)
    req=urllib.request.Request(url, data=json.dumps(body).encode() if body is not None else None, headers={**UA,**(headers or {})})
    start=time.monotonic()
    try:
        with urllib.request.urlopen(req,timeout=14) as res:
            data=json.loads(res.read(12_000_001))
            return (data,round(time.monotonic()-start,3)), "ok"
    except urllib.error.HTTPError as e:
        if e.code in (401,403,429):
            with lock: blocked.add(group)
        return None,str(e.code)
    except Exception as e:
        return None,type(e).__name__

def ign(a,b,engine):
    r,status=fetch("data.geopf.fr","/navigation/itineraire",{
        "resource":engine,"start":f"{a[0]:.6f},{a[1]:.6f}","end":f"{b[0]:.6f},{b[1]:.6f}","profile":"car",
        "optimization":"fastest","geometryFormat":"geojson","getSteps":"true","distanceUnit":"meter","timeUnit":"second","crs":"EPSG:4326","waysAttributes":"name"},service="ign")
    if not r: return None,status
    data,latency=r
    try:
        d=float(data["distance"])*{"meter":1,"kilometer":1000,"m":1,"km":1000}[data["distanceUnit"]]
        t=float(data["duration"])*{"second":1,"minute":60,"hour":3600,"s":1,"min":60,"h":3600}[data["timeUnit"]]
        legs=data["portions"]; pts=data["geometry"]["coordinates"]
        assert len(legs)==1 and len(pts)>=2 and data["geometry"]["type"]=="LineString"
        assert math.isfinite(d) and math.isfinite(t) and t>0 and d>0
        assert legs[0]["steps"]
        return {"distance":d,"seconds":t,"latency":latency,"engine":engine},"ok"
    except Exception: return None,"invalid"

def tomtom(a,b,flavor="classic"):
    loc=f"{a[1]:.6f},{a[0]:.6f}:{b[1]:.6f},{b[0]:.6f}"
    if flavor=="classic":
        path=f"/routing/1/calculateRoute/{loc}/json"
        params=[("key",KEY),("routeType","fastest"),("traffic","true"),("travelMode","car"),("computeTravelTimeFor","all"),("sectionType","traffic"),("sectionType","speedLimit"),("instructionsType","text"),("language","fr-FR"),("maxAlternatives","1")]
    else:
        path=f"/maps/orbis/routing/calculateRoute/{loc}/json"
        params=[("key",KEY),("apiVersion","2"),("routeType","fast"),("traffic","live"),("travelMode","car"),("sectionType","traffic"),("sectionType","speedLimit"),("instructionsType","text"),("language","fr-FR"),("maxAlternatives","1")]
    r,status=fetch("api.tomtom.com",path,params,service="routing-"+flavor)
    if not r: return None,status
    data,latency=r
    try:
        routes=data["routes"]; route=routes[0]; summary=route["summary"]
        d,t=float(summary["lengthInMeters"]),float(summary["travelTimeInSeconds"])
        assert d>0 and t>0 and math.isfinite(d) and math.isfinite(t)
        sections=route.get("sections",[])
        points=sum(len(leg.get("points",[])) for leg in route["legs"])
        assert points>=2
        return {"distance":d,"seconds":t,"latency":latency,"traffic":summary.get("trafficDelayInSeconds"),
                "no_traffic":summary.get("noTrafficTravelTimeInSeconds"),"alternatives":len(routes)-1,
                "speed_sections":sum(x.get("sectionType","").upper()=="SPEED_LIMIT" for x in sections),
                "traffic_sections":sum(x.get("sectionType","").upper()=="TRAFFIC" for x in sections),
                "instructions":len(route.get("guidance",{}).get("instructions",[]))},"ok"
    except Exception: return None,"invalid"

def norm(s):
    return "".join(c for c in unicodedata.normalize("NFKD",str(s).lower()) if c.isalnum() and not unicodedata.combining(c))
def search():
    cases=[("decath st martin","decathlon"),("super u pleyber","superu"),("super u plestin","superu"),
           ("tabac de la madeleine morlaix","madeleine"),("gemo saint martin des champs","gemo"),
           ("marionnaud morlaix","marionnaud"),("exatourne morlaix","exatourne"),
           ("boulangerie traon morlaix","traon"),("sb décoration morlaix","sbdecoration"),("au coin fumeur pleyber","coinfumeur")]
    results=[]
    for q,expected in cases:
        r,s=fetch("api.tomtom.com","/maps/orbis/places/suggest",body={"query":q,"origin":{"type":"point","coordinates":[-3.85,48.57]},"preferences":{"geometry":{"type":"point","coordinates":[-3.85,48.57]}},"filters":{"countryCodesIso2":["FR"],"types":["poi"]}},headers={"TomTom-Api-Key":KEY,"TomTom-Api-Version":"3","Attributes":"results.title,results.type,results.subtitles","Content-Type":"application/json"},service="places")
        if r:
            hits=r[0].get("results",[])
            # Name only: a locality match and exact business address require manual verification.
            found=any(expected in norm(h.get("title","")) for h in hits[:10] if h.get("type")=="poi")
            results.append(found)
            print("SEARCH",q,"name_match_top10",found,"count",len(hits),flush=True)
        else:
            print("SEARCH",q,"status",s,flush=True)
    print("SEARCH_SUMMARY",sum(results),"/",len(results),"successful_responses",flush=True)
    # Independent geocoding smoke (municipal/public building only).
    r,s=fetch("api.tomtom.com","/search/2/geocode/"+urllib.parse.quote("Place des Otages 29600 Morlaix",safe="")+".json",{"key":KEY,"countrySet":"FR","limit":1},service="geocode")
    print("GEOCODE",s,"has_result",bool(r and r[0].get("results")),flush=True)

def area_points():
    names=["Morlaix","Saint-Martin-des-Champs","Plourin-lès-Morlaix","Plouigneau","Pleyber-Christ",
    "Plounéour-Ménez","Saint-Thégonnec Loc-Eguiner","Landivisiau","Guiclan","Guimiliau","Lampaul-Guimiliau",
    "Plouvorn","Plouzévédé","Bodilis","Saint-Pol-de-Léon","Roscoff","Carantec","Henvic","Taulé","Penzé",
    "Locquénolé","Plouezoc'h","Plougasnou","Lanmeur","Garlan","Saint-Jean-du-Doigt","Plestin-les-Grèves",
    "Locquirec","Sizun","Commana","Berrien","Huelgoat","Carhaix-Plouguer","Brest","Landerneau","Sainte-Sève",
    "Le Cloître-Saint-Thégonnec","Scrignac","Guerlesquin","Plouaret","Lannion","Trébeurden","Lannéanou","Bolazec","Cléder"]
    codes={}
    for dep in ["29","22"]:
        r,s=fetch("geo.api.gouv.fr","/departements/"+dep+"/communes",{"fields":"nom,centre","format":"json"},service="geo")
        if r:
            for x in r[0]:
                if x.get("centre"):codes[norm(x["nom"])]=tuple(x["centre"]["coordinates"])
    towns=[(name,codes[norm(name)]) for name in names if norm(name) in codes]
    # Named public locations in Morlaix, from official address geocoder.
    streets=["Place des Otages","Place Cornic","Rue de Brest","Rue de Paris","Rue de Ploujean","Rue de la Villeneuve","Rue de la Madeleine","Rue de Kermadiou","Quai de Léon","Quai de Tréguier","Rue Gambetta","Place Charles de Gaulle","Rue de l'Hospice"]
    urban=[]
    for street in streets:
        r,s=fetch("data.geopf.fr","/geocodage/search",{"q":street+" 29600 Morlaix","limit":1,"index":"address","citycode":"29151"},service="geo-ban")
        if r and r[0].get("features"):
            f=r[0]["features"][0]; p=f.get("properties",{})
            if norm(p.get("city",""))=="morlaix" and p.get("score",0)>=.55:
                urban.append((street+" Morlaix",tuple(f["geometry"]["coordinates"])))
    print("POINTS",len(towns),"communes",len(urban),"urban points",flush=True)
    return towns,urban

def straight(a,b):
    lon,lat=a; lon2,lat2=b
    return 6371*math.hypot(math.radians(lat2-lat),math.radians(lon2-lon)*math.cos(math.radians((lat+lat2)/2)))

def sample(towns,urban):
    rng=random.Random(3012027)
    used=set(); out=[]
    buckets=[("urban",20,urban,.3,5),("local",30,towns,2,12),("mixed",30,towns,12,30),("regional",20,towns,30,85)]
    for category,n,points,lo,hi in buckets:
        pairs=[(a,b) for a,b in itertools.combinations(points,2) if lo<=straight(a[1],b[1])<hi]
        rng.shuffle(pairs)
        for a,b in pairs[:n]:
            if rng.random()<.5:a,b=b,a
            out.append((category,a,b));used.add(tuple(sorted((a[0],b[0]))))
    if len(out)<100:
        pairs=[(a,b) for a,b in itertools.combinations(towns,2) if 1<=straight(a[1],b[1])<85 and tuple(sorted((a[0],b[0]))) not in used]
        rng.shuffle(pairs)
        for a,b in pairs[:100-len(out)]:out.append(("supplement",a,b))
    return out

def one(item):
    cat,(name,a),(name2,b)=item
    # Compare both official road engines exactly as RC7 chooses their fastest validated candidate.
    first,s1=ign(a,b,"bdtopo-osrm")
    second,s2=ign(a,b,"bdtopo-valhalla")
    selected=min((x for x in (first,second) if x),key=lambda x:(x["seconds"],x["distance"]),default=None)
    tt,s3=tomtom(a,b)
    return cat,selected,tt,(s1,s2,s3)

def aggregate(label,rows):
    valid=[(i,t) for _,i,t,_ in rows if i and t]
    if not valid:
        print("SUMMARY",label,"matched 0",flush=True);return
    td=[(i["seconds"]-t["seconds"])/t["seconds"]*100 for i,t in valid]
    dd=[(i["distance"]-t["distance"])/t["distance"]*100 for i,t in valid]
    traffic=[t["traffic"] for _,t in valid if isinstance(t["traffic"],(int,float))]
    print("SUMMARY",label,json.dumps({"matched":len(valid),"attempted":len(rows),
         "time_bias_percent":round(statistics.mean(td),2),"time_mean_abs_percent":round(statistics.mean(map(abs,td)),2),
         "time_median_abs_percent":round(statistics.median(map(abs,td)),2),
         "distance_bias_percent":round(statistics.mean(dd),2),"distance_mean_abs_percent":round(statistics.mean(map(abs,dd)),2),
         "time_within_10pct":sum(abs(x)<=10 for x in td),"distance_within_5pct":sum(abs(x)<=5 for x in dd),
         "ign_faster_estimate":sum(x<0 for x in td),"tomtom_faster_estimate":sum(x>0 for x in td),
         "traffic_reported":len(traffic),"traffic_positive":sum(x>0 for x in traffic),
         "speed_limit_sections_present":sum(t["speed_sections"]>0 for _,t in valid),
         "route_alternates_present":sum(t["alternatives"]>0 for _,t in valid),
         "instructions_present":sum(t["instructions"]>0 for _,t in valid),
         "mean_minutes_abs_difference":round(statistics.mean(abs(i["seconds"]-t["seconds"])/60 for i,t in valid),2)}),flush=True)

if __name__=="__main__":
    a=(-3.827,48.578);b=(-3.848,48.523)
    for flavor in ["classic","orbis"]:
        result,status=tomtom(a,b,flavor)
        print("ROUTING_SMOKE",flavor,status,("geometry+guidance valid" if result and result["instructions"]>0 else "no verified instructions"),flush=True)
    search()
    towns,urban=area_points()
    pairs=sample(towns,urban)
    print("SAMPLE",len(pairs),flush=True)
    if len(pairs)<100: raise SystemExit("Not enough validated public points")
    rows=[]
    with ThreadPoolExecutor(max_workers=3) as pool:
        for i,row in enumerate(pool.map(one,pairs),1):
            rows.append(row)
            if i%10==0:print("PROGRESS",i,"valid paired",sum(bool(x[1] and x[2]) for x in rows),flush=True)
    aggregate("ALL",rows)
    for category in sorted(set(r[0] for r in rows)):aggregate(category,[r for r in rows if r[0]==category])
    from collections import Counter
    for i,provider in enumerate(["osrm","valhalla","tomtom"]):
        print("STATUS",provider,dict(Counter(r[3][i] for r in rows)),flush=True)
    if sum(bool(r[1] and r[2]) for r in rows)<80:raise SystemExit("Insufficient paired results")
