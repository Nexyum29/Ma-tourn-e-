/* Hent Mat : outils de tournée, fichiers tabulaires locaux et calculs de progression. */
(function(root){
 const normalize=s=>String(s??'').normalize('NFD').replace(/[\u0300-\u036f]/g,'').toLowerCase().replace(/[^a-z0-9]+/g,' ').trim();
 const parcels=s=>Math.max(1,Math.floor(Number(s?.parcels)||1));
 const sum=list=>list.reduce((n,s)=>n+parcels(s),0);
 const progress=(log,absents,stops)=>{const delivered=sum(log),absent=sum(absents),left=sum(stops),total=delivered+absent+left;return{delivered,absent,left,total,pct:total?Math.round((delivered+absent)/total*100):0}};
 const copy=s=>JSON.parse(JSON.stringify(s));
 const favorite=s=>({address:s.address,point:copy(s.point),from:s.from||'',to:s.to||'',dur:s.dur??'',constraint:s.constraint||'',priority:s.priority||'auto',color:s.color||'blue',pointSource:s.pointSource||''});
 const match=(a,b)=>normalize(a)===normalize(b);
 function csv(text){
  text=text.replace(/^\uFEFF/,'');const line=text.split(/\r?\n/,1)[0],sep=line.includes(';')?';':line.includes('\t')?'\t':',';let rows=[],row=[],cell='',quoted=false;
  for(let i=0;i<text.length;i++){let c=text[i];if(c==='"'){if(quoted&&text[i+1]==='"'){cell+='"';i++}else quoted=!quoted}else if(!quoted&&c===sep){row.push(cell);cell=''}else if(!quoted&&(c==='\r'||c==='\n')){if(c==='\r'&&text[i+1]==='\n')i++;row.push(cell);rows.push(row);row=[];cell=''}else cell+=c}
  if(quoted)throw Error('Guillemets non fermés dans le fichier CSV.');if(cell||row.length){row.push(cell);rows.push(row)}return rows;
 }
 async function xlsx(buffer){
  const v=new DataView(buffer),decode=new TextDecoder(),bytes=new Uint8Array(buffer);let e=-1;
  for(let i=buffer.byteLength-22;i>=Math.max(0,buffer.byteLength-65557);i--)if(v.getUint32(i,true)===0x06054b50){e=i;break}
  if(e<0)throw Error('Classeur Excel invalide.');const n=v.getUint16(e+10,true);let offset=v.getUint32(e+16,true);const files=new Map();
  for(let i=0;i<n;i++){if(v.getUint32(offset,true)!==0x02014b50)throw Error('Classeur Excel invalide.');const method=v.getUint16(offset+10,true),size=v.getUint32(offset+20,true),raw=v.getUint32(offset+24,true),len=v.getUint16(offset+28,true),extra=v.getUint16(offset+30,true),comment=v.getUint16(offset+32,true),pos=v.getUint32(offset+42,true),name=decode.decode(bytes.subarray(offset+46,offset+46+len));files.set(name,{pos,size,method,raw});offset+=46+len+extra+comment}
  const xml=async name=>{const f=files.get(name);if(!f)return null;if(f.raw>12e6)throw Error('Classeur trop volumineux.');const start=f.pos+30+v.getUint16(f.pos+26,true)+v.getUint16(f.pos+28,true);let data=bytes.subarray(start,start+f.size);
   if(f.method===8){if(typeof DecompressionStream==='undefined')throw Error('Excel non pris en charge sur cet appareil : utilise CSV.');const stream=new Blob([data]).stream().pipeThrough(new DecompressionStream('deflate-raw'));const reader=stream.getReader(),chunks=[];let total=0;while(true){const {value,done}=await reader.read();if(done)break;total+=value.length;if(total>12e6){await reader.cancel();throw Error('Classeur trop volumineux.')}chunks.push(value)}data=new Uint8Array(await new Blob(chunks).arrayBuffer())}else if(f.method!==0)throw Error('Compression Excel non prise en charge.');
   const doc=new DOMParser().parseFromString(decode.decode(data),'application/xml');if(doc.querySelector('parsererror'))throw Error('Document Excel invalide.');return doc};
  const book=await xml('xl/workbook.xml'),rels=await xml('xl/_rels/workbook.xml.rels'),sheet=book?.getElementsByTagNameNS('*','sheet')[0];if(!sheet)throw Error('Classeur sans feuille.');const id=sheet.getAttributeNS('http://schemas.openxmlformats.org/officeDocument/2006/relationships','id')||sheet.getAttribute('r:id'),rel=[...(rels?.getElementsByTagNameNS('*','Relationship')||[])].find(x=>x.getAttribute('Id')===id),target=rel?.getAttribute('Target')||'worksheets/sheet1.xml';
  const doc=await xml(target.startsWith('/')?target.slice(1):'xl/'+target);if(!doc)throw Error('Feuille Excel introuvable.');const shared=await xml('xl/sharedStrings.xml'),strings=[...(shared?.getElementsByTagNameNS('*','si')||[])].map(el=>[...el.getElementsByTagNameNS('*','t')].map(t=>t.textContent).join(''));
  const rows=[];for(const row of doc.getElementsByTagNameNS('*','row')){const cells=[];for(const c of row.getElementsByTagNameNS('*','c')){let col=0;for(const l of (c.getAttribute('r')||'A').match(/^[A-Z]+/)[0])col=col*26+l.charCodeAt(0)-64;if(col>200)continue;const val=c.getElementsByTagNameNS('*','v')[0]?.textContent||'',type=c.getAttribute('t');cells[col-1]=type==='s'?strings[+val]||'':type==='inlineStr'?[...c.getElementsByTagNameNS('*','t')].map(t=>t.textContent).join(''):val;}rows.push(cells);if(rows.length>2000)throw Error('Maximum 2 000 lignes par fichier.')}return rows;
 }
 const asTime=v=>{const s=String(v??'').trim();if(!s)return '';if(/^\d{1,2}:\d{2}$/.test(s)){const [h,m]=s.split(':').map(Number);if(h<24&&m<60)return String(h).padStart(2,'0')+':'+String(m).padStart(2,'0')}if(/^0(?:\.\d+)?$/.test(s)){const n=Math.round(+s*1440);return String(Math.floor(n/60)%24).padStart(2,'0')+':'+String(n%60).padStart(2,'0')}throw Error('Horaire invalide : '+s)};
 function importRows(rows){
  rows=rows.filter(r=>r.some(v=>String(v??'').trim()));if(!rows.length)throw Error('Fichier vide.');
  const headers=rows[0].map(normalize),idx=(...names)=>headers.findIndex(h=>names.includes(h)),a=idx('adresse','address','rue','adresse complete'),cp=idx('code postal','cp','postcode'),city=idx('ville','commune','city'),p=idx('colis','parcels','nombre de colis'),from=idx('debut','de','pas avant','from'),to=idx('fin','avant','au plus tard','to'),dur=idx('duree','duree min','temps sur place'),start=a>=0?1:0;
  if(start===0&&rows[0].length>1)throw Error('Colonne « Adresse » introuvable.');const result=[];
  for(let j=start;j<rows.length;j++){let r=rows[j],val=i=>String(r[i]??'').trim(),address=[val(a<0?0:a),val(cp),val(city)].filter(Boolean).join(' ');if(!address)continue;try{const f=asTime(val(from)),t=asTime(val(to)),count=val(p)?Number(val(p)):1,d=val(dur);if(!Number.isInteger(count)||count<1||count>999||f&&t&&f>t||d&&(!Number.isFinite(+d)||+d<0||+d>180))throw Error('Quantité, durée ou horaires invalides');result.push({address,parcels:count,from:f,to:t,dur:d,line:j+1})}catch(e){result.push({address,line:j+1,error:e.message})}}
  if(!result.length)throw Error('Aucune adresse à importer.');return result;
 }
 async function readImport(file){if(!file||file.size>5e6)throw Error('Fichier trop volumineux (5 Mo maximum).');const rows=/\.xlsx$/i.test(file.name)?await xlsx(await file.arrayBuffer()):/\.(csv|tsv|txt)$/i.test(file.name)?csv(await file.text()):null;if(!rows)throw Error('Choisis un fichier .xlsx ou .csv (pas .xls).');return importRows(rows)}
 function periodStats(history,period,now=new Date()){
  const start=new Date(now);start.setHours(0,0,0,0);if(period==='week')start.setDate(start.getDate()-(start.getDay()+6)%7);if(period==='month')start.setDate(1);const end=new Date(now);end.setHours(23,59,59,999);
  const items=history.filter(t=>Number(t.date)>=+start&&Number(t.date)<=+end),tot={trips:items.length,delivered:0,absent:0,left:0,stops:0};for(const t of items){tot.delivered+=sum(t.stops||[]);tot.absent+=sum(t.absents||[]);tot.left+=sum(t.left||[]);tot.stops+=(t.stops||[]).length+(t.absents||[]).length;}return tot;
 }
 root.HentTools={normalize,match,copy,parcels,sum,progress,favorite,csv,readImport,periodStats,importRows};
})(typeof window!=='undefined'?window:globalThis);
