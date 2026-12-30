/* Hent Mat – calcul des passages, priorités et optimisation sous contraintes. */
(function(root){
  'use strict';
  const minute=v=>typeof v==='string'&&/^([01]\d|2[0-3]):[0-5]\d$/.test(v)?+v.slice(0,2)*60+ +v.slice(3):null;
  const priority=s=>s?.priority==='first'?0:s?.priority==='last'?2:1;
  const nonneg=v=>Number.isFinite(+v)?Math.max(0,+v):0;
  const LUNCH='Fermeture entre midi et deux',DAY=1440;
  const compile=(list,svc,pause)=>({
    stops:list.map(s=>({from:minute(s.from),to:minute(s.to),duration:s.dur!==''&&s.dur!=null?nonneg(s.dur):nonneg(svc),lunch:s.constraint===LUNCH})),
    pauseAt:minute(pause?.time),pauseDuration:nonneg(pause?.duration)
  });
  const pauseEnd=c=>c.pauseAt+c.pauseDuration;
  function travel(t,d,c){
    if(c.pauseAt==null||!c.pauseDuration)return t+d;
    const end=pauseEnd(c);if(t>=c.pauseAt&&t<end)t=end;
    return t<c.pauseAt&&t+d>c.pauseAt?t+d+c.pauseDuration:t+d
  }
  // The driver must be able to finish the service before the midday closing.
  // Shift to the next available time until opening, pause and lunch all agree.
  // The same minutes of waiting are never added twice.
  function service(a,s,c,detail=false){
    const first=a;let lunchWait=0,openingWait=0,pauseWait=0,impossible=false;
    if(s.from!=null&&a<s.from){openingWait=s.from-a;a=s.from}
    for(let i=0;i<8;i++){
      const before=a;
      if(c.pauseAt!=null&&c.pauseDuration&&a<pauseEnd(c)&&((a>=c.pauseAt)||a+s.duration>c.pauseAt)){
        pauseWait+=pauseEnd(c)-a;a=pauseEnd(c)
      }
      if(s.lunch){
        if(s.duration>1320){impossible=true;break}
        const noon=Math.floor(a/DAY)*DAY+720,close=a<noon+120?noon:noon+DAY;
        if(a<close+120&&(a>=close||a+s.duration>close)){lunchWait+=close+120-a;a=close+120}
      }
      if(a<=before+1e-8)break;
      if(i===7)impossible=true
    }
    const late=s.to==null?0:Math.max(0,a-s.to);
    if(!detail)return a;
    let margin=s.to==null?Infinity:s.to-a;
    if(s.lunch){const noon=Math.floor(a/DAY)*DAY+720;if(a<noon)margin=Math.min(margin,noon-a-s.duration)}
    return {arrival:first,at:a,end:a+s.duration,wait:Math.max(0,a-first),openingWait,pauseWait,lunchWait,late,margin:Number.isFinite(margin)?margin:null,impossible}
  }
  // Fast mode skips allocating details and uses scalar counters; the UI uses
  // detailed mode for the real selected order only.
  function evaluate(order,M,c,dep,ret,details){
    let t=dep,prev=0,late=0,lateCount=0,drive=0,wait=0,serviceTime=0,impossibleCount=0,at=details?[]:null,visits=details?[]:null;
    for(let j=0;j<order.length;j++){
      const i=order[j],s=c.stops[i],d=M[prev]?.[i+1];
      if(!Number.isFinite(d)||d<0)return {at:[],visits:[],late:Infinity,lateCount:Infinity,end:Infinity,drive:Infinity,wait:Infinity,serviceTime:0,impossibleCount:Infinity,cost:Infinity};
      drive+=d;const arrival=travel(t,d,c);
      const entry=details?service(arrival,s,c,true):null,a=entry?entry.at:service(arrival,s,c);
      const missed=s.to==null?0:Math.max(0,a-s.to),impossible=entry?entry.impossible:s.lunch&&s.duration>1320;
      if(missed>1e-7){late+=missed;lateCount++}
      if(impossible){impossibleCount++}
      serviceTime+=s.duration;wait+=Math.max(0,a-arrival);t=a+s.duration;prev=i+1;
      if(details){at.push(a);visits.push({...entry,index:i})}
    }
    if(ret!=null){const d=M[prev]?.[ret];if(!Number.isFinite(d)||d<0)return {at:[],visits:[],late:Infinity,lateCount:Infinity,end:Infinity,drive:Infinity,wait:Infinity,serviceTime:0,impossibleCount:Infinity,cost:Infinity};drive+=d;t=travel(t,d,c)}
    const elapsed=t-dep,pauseTime=Math.max(0,elapsed-drive-serviceTime-wait);
    return {at,visits,late,lateCount,end:t,drive,wait,serviceTime,pauseTime,impossibleCount,cost:late*1000+t+drive*.1};
  }
  function simulate(order,M,list,dep,svc,ret,pause={}){return evaluate(order,M,compile(list,svc,pause),dep,ret,true)}
  function better(a,b){
    if(!b)return true;
    if(a.impossibleCount!==b.impossibleCount)return a.impossibleCount<b.impossibleCount;
    if(a.lateCount!==b.lateCount)return a.lateCount<b.lateCount;
    if(Math.abs(a.late-b.late)>1e-6)return a.late<b.late;
    return a.end+a.drive*.1<b.end+b.drive*.1-1e-6
  }
  function remainingSchedule(list,seconds,followingMinutes,dep,svc,hasEnd,pause={}){
    if(!Number.isFinite(seconds)||seconds<0||!Number.isFinite(dep))return null;
    const count=list.length+(hasEnd?1:0);
    if(!count)return {at:[],visits:[],end:dep,lateCount:0,late:0,drive:0,wait:0,serviceTime:0,pauseTime:0,impossibleCount:0};
    if(followingMinutes.length!==count-1||followingMinutes.some(d=>!Number.isFinite(d)||d<0))return null;
    const legs=[seconds/60,...followingMinutes],M=Array.from({length:count},(_,i)=>({[i+1]:legs[i]}));
    return simulate(list.map((_,i)=>i),M,list,dep,svc,hasEnd?list.length+1:null,pause)
  }
  function remainingEnd(...args){return remainingSchedule(...args)?.end??null}
  // Compute like-for-like arc sums, no straight-line distances.
  function sumArcs(order,table,ret){
    if(!Array.isArray(table))return null;
    let sum=0,p=0;for(const i of order){const d=table[p]?.[i+1];if(!Number.isFinite(d)||d<0)return null;sum+=d;p=i+1}
    if(ret!=null){const d=table[p]?.[ret];if(!Number.isFinite(d)||d<0)return null;sum+=d}return sum
  }
  // Polygons are drawn in order on the planning map. The first containing
  // polygon wins, and non-enclosed stops form the last group. Priority is
  // evaluated within each group; an explicit "go now" still overrides it.
  function cleanZones(raw){
    if(!Array.isArray(raw))return [];
    return raw.slice(0,12).filter(Array.isArray).map(poly=>poly.slice(0,160).filter(p=>p&&Number.isFinite(p.lat)&&Number.isFinite(p.lon)&&Math.abs(p.lat)<=90&&Math.abs(p.lon)<=180).map(p=>({lat:p.lat,lon:p.lon}))).filter(poly=>{
      if(poly.length<3)return false;const origin=poly[0];let area=0;
      for(let i=0;i<poly.length;i++){const a=poly[i],b=poly[(i+1)%poly.length];area+=(a.lon-origin.lon)*(b.lat-origin.lat)-(b.lon-origin.lon)*(a.lat-origin.lat)}
      return Math.abs(area)>1e-12
    })
  }
  function containsPoint(poly,p){
    if(!p||!Number.isFinite(p.lat)||!Number.isFinite(p.lon))return false;
    let inside=false;
    for(let i=0,j=poly.length-1;i<poly.length;j=i++){
      const a=poly[j],b=poly[i],dx=b.lon-a.lon,dy=b.lat-a.lat,ux=p.lon-a.lon,uy=p.lat-a.lat,len=dx*dx+dy*dy;
      if(len>0&&Math.abs(dx*uy-dy*ux)<=1e-10*Math.sqrt(len)&&ux*dx+uy*dy>=0&&ux*dx+uy*dy<=len)return true;
      if((a.lat>p.lat)!==(b.lat>p.lat)&&p.lon<(b.lon-a.lon)*(p.lat-a.lat)/(b.lat-a.lat)+a.lon)inside=!inside;
    }return inside
  }
  const zoneIndex=(p,zones)=>zones.findIndex(poly=>containsPoint(poly,p));
  function zoneRank(s,zones){const i=zoneIndex(s.point,zones);return (i<0?zones.length:i)*3+priority(s)}
  async function optimize(M,list,dep,svc,ret,check=()=>{},pause={},forced=-1,zones=[]){
    zones=cleanZones(zones);const ids=list.map((_,i)=>i),c=compile(list,svc,pause),ranks=ids.map(i=>i===forced?-1:zoneRank(list[i],zones));
    const group=o=>o.slice().sort((a,b)=>ranks[a]-ranks[b]),score=o=>evaluate(o,M,c,dep,ret,false);
    const greedy=smart=>{
      const left=[...ids],o=[];let p=0,t=dep;
      while(left.length){
        let bestAt=0,best=Infinity,rank=Infinity;
        for(let j=0;j<left.length;j++){
          const i=left[j],r=ranks[i],d=M[p][i+1];if(r>rank)continue;
          const s=c.stops[i],raw=travel(t,d,c),a=service(raw,s,c);
          const slack=s.to==null?Infinity:s.to-a;
          // Prefer nearby feasible stops, urgent deadlines and low waiting.
          const value=smart?d+(a-raw)*.65+(slack<0?3000+Math.abs(slack)*3:0)-(slack>=0&&slack<50?(50-slack)*.6:0):d;
          if(r<rank||value<best){rank=r;best=value;bestAt=j}
        }
        const i=left.splice(bestAt,1)[0],s=c.stops[i];t=service(travel(t,M[p][i+1],c),s,c)+s.duration;p=i+1;o.push(i)
      }return o
    };
    const due=group(ids.slice().sort((a,b)=>(c.stops[a].to??Infinity)-(c.stops[b].to??Infinity)||((c.stops[a].from??0)-(c.stops[b].from??0))));
    const seeds=[group(ids),greedy(false),greedy(true),due];
    const unique=[...new Map(seeds.map(o=>[o.join(','),{o,c:score(o)}])).values()];
    unique.sort((a,b)=>better(a.c,b.c)?-1:better(b.c,a.c)?1:0);
    let best=unique[0]?.o??[],bc=unique[0]?.c,chunkAt=performance.now(),checks=0;
    const n=list.length,large=n>60,deadline=performance.now()+(large?2800:1800);
    // Directed travel times are not assumed symmetric. Every candidate is
    // evaluated with the real windows and travel matrix. Keep the best seed
    // even if the bounded local search is interrupted by its time budget.
    for(const seed of unique.slice(0,large?2:3)){
      let o=seed.o.slice(),sc=seed.c;
      for(let pass=0;pass<(large?3:6)&&performance.now()<deadline;pass++){
        let improved=false;
        for(let i=0;i<n&&performance.now()<deadline;i++){
          // Nearby route indices plus a handful of geographically promising
          // insertion sites. This avoids exhaustive n³ work for large tours.
          const id=o[i],rank=ranks[id],targets=[];
          if(large){
            const set=new Set();for(let j=Math.max(0,i-12);j<=Math.min(n-1,i+12);j++)if(j!==i&&ranks[o[j]]===rank)set.add(j);
            const near=o.map((x,j)=>({j,c:M[id+1][x+1]})).filter(x=>x.j!==i&&ranks[o[x.j]]===rank).sort((a,b)=>a.c-b.c).slice(0,8);
            for(const x of near){set.add(x.j);if(x.j+1<n&&ranks[o[x.j+1]]===rank)set.add(x.j+1)}
            targets.push(...set)
          }else for(let j=0;j<n;j++)if(j!==i&&ranks[o[j]]===rank)targets.push(j);
          for(const j of targets){
            if(j===i||ranks[o[i]]!==ranks[o[j]])continue;
            const candidate=o.slice();candidate.splice(j,0,candidate.splice(i,1)[0]);const a=score(candidate);
            if(better(a,sc)){o=candidate;sc=a;improved=true}
            else if(i<j){const flipped=[...o.slice(0,i),...o.slice(i,j+1).reverse(),...o.slice(j+1)],b=score(flipped);if(better(b,sc)){o=flipped;sc=b;improved=true}}
            if(better(sc,bc)){best=o.slice();bc=sc}
            if(++checks%64===0){check();if(performance.now()-chunkAt>10){await new Promise(r=>setTimeout(r,0));check();chunkAt=performance.now()}if(performance.now()>=deadline)break}
          }
        }
        if(!improved)break
      }
      if(performance.now()>=deadline)break
    }
    check();return best
  }
  const api={simulate,optimize,priority,remainingEnd,remainingSchedule,sumArcs,better,containsPoint,zoneIndex,zoneRank,cleanZones};root.HentTour=api;if(typeof module!=='undefined')module.exports=api;
})(typeof window!=='undefined'?window:globalThis);
