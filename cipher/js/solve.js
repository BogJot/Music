// Взлом без ключа: перебор, подъём по n-граммам, словарные ключи и автоматический разбор цепочек.
(function(){
const F=function(X){
'use strict';
const {EN,RU,RU32,mod,range,chunk}=X;
let sd=20120104;const rnd=()=>{sd^=sd<<13;sd^=sd>>>17;sd^=sd<<5;return(sd>>>0)/4294967296},ri=n=>Math.floor(rnd()*n);
X.seed=s=>{sd=s||1};
const lg=Math.log10,shuf=a=>{for(let i=a.length-1;i>0;i--){const j=ri(i+1);[a[i],a[j]]=[a[j],a[i]]}return a};
const nop=()=>{};
const lang=(t,l)=>l&&l!=='auto'?l:X.abc('auto',t)===RU?'ru':'en';
const str=(ix,L)=>{let s='';for(const i of ix)s+=L.A[i];return s};
const put=(t,ix,L)=>X.relay(t,L.A,str(ix,L));
const lfact=n=>{let s=0;for(let i=2;i<=n;i++)s+=lg(i);return s};
const perms=a=>{const r=[],n=a.length,go=(k,c,u)=>{if(k===n){r.push(c);return}for(let i=0;i<n;i++)if(!(u>>i&1))go(k+1,[...c,a[i]],u|1<<i)};go(0,[],0);return r};
// Сумма квадграмм массива целиком
const Q=(a,L)=>{const n=L.n,n3=n*n*n,q=L.q,N=a.length;if(N<4)return L.rmean;let h=(a[0]*n+a[1])*n+a[2],s=0;for(let i=3;i<N;i++){h=(h%n3)*n+a[i];s+=q[h]}return s};
// Перевод средней квадграммы в «довод» (десятичный логарифм правдоподобия)
const evq=(sum,n,L)=>n<4?-9:(sum/(n-3)-(L.mean+L.rmean)/2)*n*.4;
const sp=(t,l)=>/\s/.test(t.trim())||t.length<5?null:X.spaced(t,l);
const evOf=t=>X.rate(t).ev;
// Приведение к общему виду: {l,id,p,t,ev,c,s}
const mk=(l,id,p,t,c,ev)=>{ev=ev??evOf(t);return{l,id,p,t,ev,c,s:ev-c}};
const top=(a,k=12)=>{const m=new Map();for(const r of a){const h=r.t.toLowerCase().replace(/ё/g,'е'),o=m.get(h);if(!o||o.s<r.s)m.set(h,r)}return[...m.values()].sort((x,y)=>y.s-x.s).slice(0,k)};
X.top=top;
const fin=(a,k)=>top(a,k).map(r=>{const q=X.rate(r.t);if(q.l&&q.l!=='gem'&&!r.sp){const s=sp(r.t,q.l);if(s)r.sp=s}return r});
const smallKey=(k)=>{for(let m=1;m<=k.length>>1;m++)if(k.length%m===0&&k===k.slice(0,m).repeat(k.length/m))return k.slice(0,m);return k};

// ---- столбцовый решатель для любых периодических шифров ----
// V[j][o] — открытые буквы столбца j при выборе o
const cols=(V,n,L,rs=3,tick=nop)=>{
  const m=V.length,buf=new Uint8Array(n);let best=null;
  const setc=(j,o)=>{const v=V[j][o];for(let i=j,k=0;i<n;i+=m,k++)buf[i]=v[k]};
  const ini=V.map(v=>v.map((c,o)=>{let s=0;for(const x of c)s+=L.ul[x];return[s,o]}).sort((a,b)=>b[0]-a[0]).map(x=>x[1]));
  for(let r=0;r<rs;r++){
    const cur=ini.map(a=>r===0?a[0]:a[Math.min(a.length-1,Math.floor(rnd()*rnd()*(r>rs/2?a.length:6)))]);
    cur.forEach((o,j)=>setc(j,o));let s=Q(buf,L),imp=true,g=0;
    while(imp&&g++<30){imp=false;for(const j of shuf(range(m))){let bo=cur[j];for(let o=0;o<V[j].length;o++){if(o===cur[j])continue;setc(j,o);const q=Q(buf,L);if(q>s+1e-6){s=q;bo=o;imp=true}}cur[j]=bo;setc(j,bo)}}
    if(!best||s>best.s)best={s,k:cur.slice(),a:buf.slice()};
  }
  return best;
};
const colText=(ix,m)=>range(m).map(j=>{const r=[];for(let i=j;i<ix.length;i+=m)r.push(ix[i]);return r});
const VT={
  vig:(c,n)=>range(n).map(k=>Uint8Array.from(c,x=>mod(x-k,n))),
  beau:(c,n)=>range(n).map(k=>Uint8Array.from(c,x=>mod(k-x,n))),
  auto:(c,n)=>range(n).map(k=>{let q=k;return Uint8Array.from(c,x=>q=mod(x-q,n))}),
  gron:(c,n)=>range(10).map(k=>Uint8Array.from(c,x=>mod(x-k,n))),
};
const TN={vig:'Виженер',beau:'Бофор',vbeau:'Вариант Бофора',auto:'Автоключ',gron:'Гронсфельд'};
const RID={vig:'vig',beau:'beau',vbeau:'vbeau',auto:'autokey',gron:'gron'};
// Буквенные алфавиты, которые стоит попробовать: русский бывает из 32 и из 33 букв
const views=(t,l)=>{if(lang(t,l)==='en')return[{L:X.lm('en'),A:EN,k:'en'}];const L=X.lm('ru'),r=[{L,A:RU32,k:'ru32'}];r.unshift({L,A:RU,k:'ru'});return r};
// Индексы в алфавите A переводим в модель L (Ё считаем за Е)
const toL=(A,L)=>{const m=[...A].map(c=>L.A.indexOf(c==='Ё'?'Е':c));return a=>Uint8Array.from(a,x=>m[x])};
X.crackVig=(t,o={},tick=nop)=>{
  const out=[];const types=o.type&&o.type!=='all'?[o.type]:['vig','beau','auto','gron'];
  for(const {L,A,k} of views(t,o.l)){const ixA=X.idx(t,A),N=ixA.length;if(N<8)continue;const n=Math.min(N,700),ix=ixA.slice(0,n),cv=toL(A,L),M=A.length;
    const lo=o.m?+o.m:1,hi=o.m?+o.m:Math.min(o.max||24,Math.floor(n/3));
    for(const ty of types){const al=ty==='gron'?10:M;const pre=[];
      for(let m=lo;m<=hi;m++){tick('Период '+m+', '+TN[ty],(m-lo)/(hi-lo+1));const V=colText(ix,m).map(c=>VT[ty](c,M).map(cv));const b=cols(V,n,L,m<3?1:o.fast?2:5);pre.push({m,b,sc:evq(b.s,n,L)-m*lg(al)})}
      pre.sort((a,b)=>b.sc-a.sc);
      for(const{m,b}of pre.slice(0,4)){let key=ty==='gron'?b.k.join(''):b.k.map(i=>A[i]).join('');if(ty!=='auto')key=smallKey(key);const p={key,abc:k};if(ty==='auto')p.m='p';let r;try{r=X.run(RID[ty],t,p)}catch{continue}
        const isW=X.lm(L.l).lp.has(key.toLowerCase().replace(/ё/g,'е'));out.push(mk(`${TN[ty]}, ключ ${key}`,RID[ty],p,r,isW?Math.min(4.4,key.length*lg(al)):key.length*lg(al)*.8+1));
        // то же самое, но ключ другого знака: вдруг там слово
        if(ty==='vig'){const nk=[...key].map(c=>A[mod(-A.indexOf(c),M)]).join('');if(X.lm(L.l).lp.has(nk.toLowerCase().replace(/ё/g,'е'))&&nk.length>2)out.push(mk(`${TN.vbeau}, ключ ${nk}`,'vbeau',{key:nk,abc:k},r,4))}}
    }}
  return fin(out);
};
// Запуск записи каталога с её значениями по умолчанию
X.run=(id,t,p={},f='dec')=>{const c=X.by[id],d={};for(const q of c.p)d[q.k]=q.v;return c[f](t,{...d,...p})};

// ---- простая замена ----
// S: номера символов, k символов. Возвращает ключ: символ -> буква
const climb=(S,k,L,rs,tick,score)=>{
  const n=L.n,N=S.length,cnt=new Array(n).fill(0);for(const x of S)cnt[x]++;
  const bySym=range(n).sort((a,b)=>cnt[b]-cnt[a]),byL=range(n).sort((a,b)=>L.u[b]-L.u[a]);
  const buf=new Uint8Array(N);const ev=K=>{for(let i=0;i<N;i++)buf[i]=K[S[i]];return score(buf)};
  const res=[];let hits=0,bs=-1e9;
  const pairs=[];for(let i=0;i<n;i++)for(let j=i+1;j<n;j++)if(i<k)pairs.push([i,j]);
  for(let r=0;r<rs;r++){tick(`Замена: попытка ${r+1} из ${rs}`,r/rs);
    const K=new Uint8Array(n);bySym.forEach((s,i)=>K[s]=byL[i]);if(r)for(let q=0;q<(r%3===0?60:12);q++){const a=ri(n),b=r%3===0?ri(n):Math.min(n-1,a+1+ri(4));const x=bySym[a],y=bySym[b];[K[x],K[y]]=[K[y],K[x]]}
    let s=ev(K),imp=true;
    while(imp){imp=false;for(const[a,b]of shuf(pairs)){[K[a],K[b]]=[K[b],K[a]];const q=ev(K);if(q>s+1e-6){s=q;imp=true}else[K[a],K[b]]=[K[b],K[a]]}}
    if(s>bs+1e-4){bs=s;hits=0}else if(Math.abs(s-bs)<1e-3)hits++;
    if(!res.some(x=>Math.abs(x.s-s)<1e-3))res.push({s,K:K.slice()});
    if(hits>=4&&r>8)break;
  }
  return res.sort((a,b)=>b.s-a.s).slice(0,8);
};
// Довод по словам, если границы слов известны
const wordEv=(lens,L)=>a=>{let i=0,s=0;for(const w of lens){let k='';for(let j=0;j<w;j++)k+=L.low[a[i++]];const p=L.lp.get(k);s+=p!==undefined?p-w*L.bg+.3:-.5-w*.35}return s};
X.crackMono=(t,o={},tick=nop)=>{
  // символы: буквы текста, а если это не буквы, то любые непробельные знаки или группы
  const l=lang(t,o.l);const L=X.lm(o.to&&o.to!=='auto'?o.to:l);let toks,sep=null;const letters=X.only(t,l==='ru'?RU:EN);
  const other=t.replace(/[\s\p{L}.,!?;:"'()«»—–-]/gu,'').length;
  if(o.unit==='tok')toks=t.trim().split(/[\s,;]+/);
  else if(o.unit==='2')toks=chunk(t.replace(/\s/g,''),2);
  else if(o.unit==='char'||(letters.length<t.replace(/\s/g,'').length*.6)||other>t.length*.15){toks=/^(\d{1,3}[\s,;]+)+\d{1,3}\s*$/.test(t)?t.trim().split(/[\s,;]+/):/^[\d\s]+$/.test(t)&&t.replace(/\s/g,'').length%2===0?chunk(t.replace(/\s/g,''),2):[...t].filter(c=>/\S/.test(c));}
  else toks=[...letters.replace(/Ё/g,l==='ru'?'Е':'Ё')];
  const isL=toks.join('')===letters.replace(/Ё/g,'Е')&&l===L.l;
  const sy=[...new Set(toks)],id=new Map(sy.map((s,i)=>[s,i])),S0=toks.map(x=>id.get(x));
  if(toks.length<6)throw Error('Нужно хотя бы 6 букв, а для уверенного результата 60 и больше');
  if(sy.length>L.n)return X.crackHomo(toks,L,tick);
  const N=Math.min(S0.length,600),S=Uint8Array.from(S0.slice(0,N));
  let res=climb(S,sy.length,L,N<80?60:o.fast?14:36,tick,a=>Q(a,L));
  // короткие тексты добираем по словарю
  let lens=null;if(/\s/.test(t.trim())&&isL){lens=(t.toUpperCase().match(l==='ru'?/[А-ЯЁ]+/g:/[A-Z]+/g)||[]).map(w=>w.length);if(lens.reduce((a,b)=>a+b,0)!==S0.length)lens=null;else{let q=0,c=[];for(const w of lens){if(q+w>N)break;q+=w;c.push(w)}lens=c}}
  if(N<=220&&(lens||N<=110)){const ws=lens?wordEv(lens,L):a=>{let s='';for(const i of a)s+=L.low[i];return X.segment(s,L).ev};const wl=lens?lens.reduce((a,b)=>a+b,0):N;const S2=S.slice(0,wl),buf=new Uint8Array(wl);
    const sc=K=>{for(let i=0;i<wl;i++)buf[i]=K[S2[i]];return ws(buf)+(lens?evq(Q(buf,L),wl,L)*.35:0)};const n=L.n,all=[];
    const starts=res.slice(0,lens?8:4);for(let g=0;g<starts.length*(lens?6:1);g++){tick('Уточнение по словарю',g/(starts.length*(lens?6:1)));const K=starts[g%starts.length].K.slice();if(g>=starts.length)for(let z=0;z<4;z++){const a=ri(n),b=ri(n);[K[a],K[b]]=[K[b],K[a]]}let s=sc(K),imp=true,h=0;while(imp&&h++<12){imp=false;for(let i=0;i<sy.length;i++)for(let j=i+1;j<n;j++){[K[i],K[j]]=[K[j],K[i]];const q=sc(K);if(q>s+1e-6){s=q;imp=true}else[K[i],K[j]]=[K[j],K[i]]}}all.push({s,K})}
    res=all.sort((a,b)=>b.s-a.s).concat(res).slice(0,10)}
  const cost=Math.min(lfact(L.n)-lfact(L.n-sy.length),lg(27)*sy.length);
  return fin(res.map(({K})=>{const pl=S0.map(i=>K[i]);const txt=isL?put(t,pl,L):str(pl,L);const m=sy.map((s,i)=>s+'→'+L.A[K[i]]).sort().join(' ');
    let p=null;if(isL){const own=[...L.A].map(()=>'');sy.forEach((s,i)=>own[K[i]]=s);const free=[...L.A].filter(c=>!own.includes(c));p={key:own.map(c=>c||free.shift()).join(''),abc:l==='ru'?'ru32':'en'}}
    return{...mk('Простая замена',isL?'keysub':null,p,txt,cost),map:m}}),6);
};
// ---- омофоническая замена: символов больше, чем букв ----
X.crackHomo=(toks,L,tick=nop)=>{
  const sy=[...new Set(toks)],k=sy.length,id=new Map(sy.map((s,i)=>[s,i])),S=toks.map(x=>id.get(x)),N=S.length,n=L.n;
  if(k>N*.45)throw Error(`Разных знаков ${k} на ${N}: слишком мало повторов, чтобы подобрать замену`);
  const pos=sy.map(()=>[]);S.forEach((s,i)=>pos[s].push(i));const win=pos.map(p=>[...new Set(p.flatMap(i=>[i,i+1,i+2,i+3]))].filter(i=>i>2&&i<N));
  const P=new Uint8Array(N),q=L.q,q4=i=>q[((P[i-3]*n+P[i-2])*n+P[i-1])*n+P[i]];const cu=[];let c=0;for(const x of L.u)cu.push(c+=x);const pick=()=>{const r=rnd();return Math.max(0,cu.findIndex(x=>x>=r))};
  const bal=(c,j)=>c<=0?0:c*lg(c/(N*L.u[j]))*2.2;const all=[];
  const RS=6,IT=260000;for(let r=0;r<RS;r++){const K=sy.map(pick);const C=new Array(n).fill(0);S.forEach((s,i)=>{P[i]=K[s];C[K[s]]++});let cur=0;for(let i=3;i<N;i++)cur+=q4(i);for(let j=0;j<n;j++)cur-=bal(C[j],j);let bs=cur,bk=K.slice();
    for(let it=0;it<IT;it++){if(it%20000===0)tick(`Омофоны: запуск ${r+1} из ${RS}`,(r+it/IT)/RS);const T=9*(1-it/IT)**1.5+.35,s=ri(k),o=K[s],w=pick();if(w===o)continue;const ps=pos[s],f=ps.length;let d=0;for(const i of win[s])d-=q4(i);for(const i of ps)P[i]=w;for(const i of win[s])d+=q4(i);d+=bal(C[o],o)+bal(C[w],w)-bal(C[o]-f,o)-bal(C[w]+f,w);
      if(d>=0||rnd()<Math.exp(d/T)){K[s]=w;C[o]-=f;C[w]+=f;cur+=d;if(cur>bs){bs=cur;bk=K.slice()}}else for(const i of ps)P[i]=o}
    all.push({s:bs,K:bk})}
  all.sort((a,b)=>b.s-a.s);
  return fin(all.map(({K})=>({...mk('Омофоническая замена',null,null,str(S.map(i=>K[i]),L),k*lg(n)*.8),map:sy.map((s,i)=>s+'→'+L.A[K[i]]).join(' ')})),4);
};

// ---- перестановки ----
const permOf=(id,p,n)=>{let s='';for(let i=0;i<n;i++)s+=String.fromCharCode(0xE000+i);const r=X.run(id,s,{...p,kp:'all'});const a=new Uint16Array(n);let k=0;for(let i=0;i<r.length&&k<n;i++){const c=r.charCodeAt(i)-0xE000;if(c>=0&&c<n)a[k++]=c}return k===n?a:null};
const RTN=()=>Object.fromEntries((X.by.route.p.find(q=>q.k==='r').o));
const listPerms=(n,big)=>{const r=[],add=(l,id,p)=>{try{const a=permOf(id,p,n);if(a)r.push({l,id,p,a})}catch{}};
  for(let k=2;k<=Math.min(n-1,big?40:16);k++)for(let o=0;o<2*k-2;o++)add(`Изгородь, рельсов ${k}${o?', смещение '+o:''}`,'rail',{k,off:o});
  for(let w=2;w<=Math.min(n-1,big?n>>1:40);w++)add('Сцитала, ширина '+w,'scyt',{w});
  const R=RTN();for(let w=2;w<=Math.min(n>>1,big?60:24);w++)if(n%w===0||(big&&w<=12))for(const k in R)add(`Маршрут «${R[k]}», ширина ${w}`,'route',{w,r:k});
  add('Квадрат Цезаря','cbox',{});add('Соседние буквы парами','swap',{});add('Задом наперёд','rev',{m:'all'});
  for(let k=2;k<Math.min(n,big?200:30);k++)if(X.gcd(k,n)===1)add(`Каждая ${k}-я буква по кругу`,'nth',{n:k,s:1,w:true});
  for(const s of[3,4,5,6,7,8])if(n%(s*s)===0)add(`Магический квадрат ${s}×${s}`,'msq',{m:X.magic(s).flat().join(' ')});
  if(big)for(let k=3;k<=5;k++)for(const q of perms(range(k)))add('Изгородь с ключом '+q.map(x=>x+1).join(' '),'redef',{key:q.map(x=>x+1).join(' '),off:0});
  return r};
X.crackRoutes=(t,o={},tick=nop)=>{
  const L=X.lm(lang(t,o.l)),s=X.only(t,L.l==='ru'?RU:EN),ix=X.lidx(t,L),n=ix.length;if(n<4||n>6000)return[];const P=listPerms(n,!o.fast),out=[],buf=new Uint8Array(n);tick('Маршрутные перестановки',.2);
  const rv=ix.slice().reverse();
  for(const p of P)for(const v of[0,1]){if(v&&p.id==='rev')continue;const a=v?rv:ix;for(let i=0;i<n;i++)buf[i]=a[p.a[i]];out.push({p,v,q:Q(buf,L)})}
  out.sort((a,b)=>b.q-a.q);const c=lg(P.length*2);
  return fin(out.slice(0,n<12?200:25).map(({p,v})=>{const src=v?X.rev(s):s;let r='';for(let i=0;i<n;i++)r+=src[p.a[i]];return mk((v?'Задом наперёд, затем ':'')+p.l,p.id,p.p,r,c+(v?.5:0))}));
};
X.crackColumn=(t,o={},tick=nop)=>{
  const L=X.lm(lang(t,o.l)),s=X.only(t,L.l==='ru'?RU:EN),ixF=X.lidx(t,L),n=ixF.length;if(n<8)throw Error('Нужно хотя бы 8 букв');if(n>2500)throw Error('Возьмите кусок до 2500 букв');
  const ix=Uint8Array.from(ixF),out=[],buf=new Uint8Array(n);const lo=o.w?+o.w:2,hi=o.w?+o.w:Math.min(o.fast?16:o.max||26,n>>1);
  for(let w=lo;w<=hi;w++){tick('Столбцы: ширина '+w,(w-lo)/(hi-lo+1));
    const h=Math.ceil(n/w),lng=n%w||w;
    const dcol=K=>{let k=0;for(let j=0;j<w;j++){const c=K[j],len=c<lng?h:h-1;for(let i=0,q=c;i<len;i++,q+=w)buf[q]=ix[k++]}return Q(buf,L)};
    const drow=K=>{for(let r=0,b=0;b<n;r++,b+=w){if(b+w>n){let k=b;for(let j=0;j<w;j++)if(b+K[j]<n)buf[b+K[j]]=ix[k++]}else for(let j=0;j<w;j++)buf[b+K[j]]=ix[b+j]}return Q(buf,L)};
    for(const[ty,f]of[['column',dcol],['block',drow]]){let best=null;
      if(w<=(n>400?6:7)){for(const K of perms(range(w))){const q=f(K);if(!best||q>best.q)best={q,K:K.slice()}}}
      else{const RS=o.fast?4:8,IT=600*w,inv=K=>{const r=Array(w);for(let i=0;i<w;i++)r[K[i]]=i;return r};let hit=0;
        for(let r=0;r<RS&&hit<2;r++){let K=shuf(range(w)),q=f(K),bq=q,bK=K;for(let it=0;it<IT;it++){const T=20*(1-it/IT)+.1,back=rnd()<.5;let R=back?inv(K):K.slice(); // ходы и по столбцам, и по их местам
            if(ri(3)===0){const a=ri(w),b=ri(w),x=R[a];R[a]=R[b];R[b]=x}else{const a=ri(w),m=1+ri(Math.max(1,w>>1)),seg=R.splice(a,m);R.splice(ri(R.length+1),0,...seg)}if(back)R=inv(R);
            const v=f(R);if(v>=q||rnd()<Math.exp((v-q)*2.3/T)){q=v;K=R;if(q>bq){bq=q;bK=K}}}
          if(!best||bq>best.q+1e-6){best={q:bq,K:bK};hit=0}else if(Math.abs(bq-best.q)<1e-6)hit++}}
      const rots=[0,1,w-1,2,w-2].map(d=>best.K.map(x=>(x+d)%w)).map(K=>[f(K),K]).filter(x=>x[0]>best.q-6);for(const[,KK]of rots){const rank=[];KK.forEach((c,i)=>rank[c]=i+1);const key=rank.join(' ');let r;try{r=X.run(ty,s,{key})}catch{continue}
      out.push(mk((ty==='column'?'Столбцы, порядок ':'Блоки, порядок ')+key,ty,{key},r,Math.min(lfact(w)+1,w*.75+2)))}}
    if(n>60&&!o.w&&out.some(x=>x.ev>n*.4))break}
  // поворотная решётка: по одной прорези из каждой четвёрки клеток
  for(const g of[4,6,8,10])if(n%(g*g)===0){tick('Решётка '+g+'×'+g,.95);const orb=[],seen=new Set();for(let y=0;y<g;y++)for(let x=0;x<g;x++){let c=[y,x],o=[];for(let k=0;k<4;k++){o.push(c[0]*g+c[1]);c=[c[1],g-1-c[0]]}if(seen.has(o[0]))continue;o.forEach(z=>seen.add(z));orb.push(o)}
    const g2=g*g,m=orb.length,rot=new Map();orb.forEach(o=>o.forEach((z,i)=>rot.set(z,o[(i+1)%4])));
    for(const d of['cw','cc']){const f=K=>{let c=K.map((k,i)=>orb[i][k]),all=[];for(let r=0;r<4;r++){all.push(...c.slice().sort((a,b)=>a-b));c=c.map(z=>d==='cw'?rot.get(z):rot.get(rot.get(rot.get(z))))}for(let b=0;b<n;b+=g2)for(let i=0;i<g2;i++)buf[b+i]=ix[b+all[i]];return Q(buf,L)};let best=null;
      for(let r=0;r<(g===4?12:g===6?60:90);r++){const K=orb.map(()=>ri(4));let q=f(K),imp=true;while(imp){imp=false;for(let a=0;a<m;a++){for(let v=0;v<4;v++){const o=K[a];if(o===v)continue;K[a]=v;const z=f(K);if(z>q+1e-6){q=z;imp=true}else K[a]=o}for(let b=a+1;b<m;b++)for(let v=0;v<16;v++){const oa=K[a],ob=K[b];K[a]=v>>2;K[b]=v&3;const z=f(K);if(z>q+1e-6){q=z;imp=true}else{K[a]=oa;K[b]=ob}}}}if(!best||q>best.q)best={q,K:K.slice()}}
      const h=best.K.map((k,i)=>orb[i][k]+1).sort((a,b)=>a-b).join(' ');out.push(mk(`Решётка ${g}×${g}, прорези ${h}`,'grille',{n:g,h,d},X.run('grille',s,{n:g,h,d}),m*.6+.5))}}
  return fin(out);
};

// ---- шифры с ключевыми таблицами: имитация отжига ----
const DEC={
  playfair:(c,n,A,PA,B,PB,w,h,o)=>{for(let i=0;i+1<n;i+=2){const a=PA[c[i]],b=PA[c[i+1]],ra=a/w|0,ca=a%w,rb=b/w|0,cb=b%w;if(ra===rb){o[i]=A[ra*w+(ca+w-1)%w];o[i+1]=A[rb*w+(cb+w-1)%w]}else if(ca===cb){o[i]=A[(ra+h-1)%h*w+ca];o[i+1]=A[(rb+h-1)%h*w+cb]}else{o[i]=A[ra*w+cb];o[i+1]=A[rb*w+ca]}}},
  twosq:(c,n,A,PA,B,PB,w,h,o)=>{for(let i=0;i+1<n;i+=2){const a=PA[c[i]],b=PB[c[i+1]];if(a%w===b%w){o[i]=c[i];o[i+1]=c[i+1]}else{o[i]=A[(a/w|0)*w+b%w];o[i+1]=B[(b/w|0)*w+a%w]}}},
  foursq:(c,n,A,PA,B,PB,w,h,o)=>{for(let i=0;i+1<n;i+=2){const a=PA[c[i]],b=PB[c[i+1]];o[i]=(a/w|0)*w+b%w;o[i+1]=(b/w|0)*w+a%w}},
  bifid:(c,n,A,PA,B,PB,w,h,o,per)=>{per=per||n;const T=DEC.tmp;for(let s=0;s<n;s+=per){const m=Math.min(per,n-s);for(let i=0;i<m;i++){const p=PA[c[s+i]];T[2*i]=p/w|0;T[2*i+1]=p%w}for(let i=0;i<m;i++)o[s+i]=A[T[i]*w+T[m+i]]}},
};
X.crackSquare=(t,o={},tick=nop)=>{
  const ty=o.type||'playfair',l=lang(t,o.l),L=X.lm(l),sq=o.sq&&o.sq!=='auto'?o.sq:l==='ru'?'r8':ty==='foursq'&&/J/i.test(t)?'q5':'5',[,AL,w,h]=X.SQ[sq];
  const s=X.only(X.nrm(t,AL),AL),N0=s.length;if(N0<30)throw Error('Нужно хотя бы 30 букв, а лучше больше 150');if(ty==='bifid'&&w!==h)throw Error('Бифид без ключа взламывается только в квадратной таблице');
  const N=Math.min(N0,420)&~1,ct=Uint8Array.from(s.slice(0,N),c=>AL.indexOf(c)),k=AL.length,cv=Uint8Array.from(AL,c=>Math.max(0,L.A.indexOf(c))),two=ty==='twosq'||ty==='foursq';DEC.tmp=new Uint8Array(2*N+2);
  const f=DEC[ty],o1=new Uint8Array(N),buf=new Uint8Array(N);
  const run=(per,its,lab,a,b)=>{const A=shuf(range(k)),B=shuf(range(k)),PA=new Uint8Array(k),PB=new Uint8Array(k);const sy=()=>{for(let i=0;i<k;i++){PA[A[i]]=i;PB[B[i]]=i}};sy();
    const ev=()=>{f(ct,N,A,PA,B,PB,w,h,o1,per);for(let i=0;i<N;i++)buf[i]=cv[o1[i]];return Q(buf,L)};let cur=ev(),bs=cur,bA=A.slice(),bB=B.slice();const T0=o.T0||(ty==='playfair'?6:two?12:o.per===0||per===0?25:18),T1=o.T1||(ty==='playfair'?11:two?4:per===0?5:4);
    for(let it=0;it<its;it++){if(it%5000===0)tick(lab,a+(b-a)*it/its);const T=T0*(1-it/its)+T1,K=two&&rnd()<.5?B:A,P=K===A?PA:PB,z=ri(50);let und=null;
      if(z>4||two&&z>1){const i=ri(k),j=ri(k);if(i===j)continue;const x=K[i];K[i]=K[j];K[j]=x;P[K[i]]=i;P[K[j]]=j;const q=ev();if(q>=cur||rnd()<Math.exp((q-cur)*2.3/T)){cur=q}else{const x=K[i];K[i]=K[j];K[j]=x;P[K[i]]=i;P[K[j]]=j}}
      else{und=K.slice();let R;const C=und;if(z===0){const a=ri(h),b=ri(h);R=C.map((_,i)=>{const r=i/w|0,c=i%w;return C[(r===a?b:r===b?a:r)*w+c]})}else if(z===1){const a=ri(w),b=ri(w);R=C.map((_,i)=>{const r=i/w|0,c=i%w;return C[r*w+(c===a?b:c===b?a:c)]})}else if(z===2)R=C.slice().reverse();else if(z===3)R=C.map((_,i)=>C[(h-1-(i/w|0))*w+i%w]);else if(w===h)R=C.map((_,i)=>C[(i%w)*w+(i/w|0)]);else R=C.map((_,i)=>C[(i/w|0)*w+w-1-i%w]);
        R.forEach((x,i)=>K[i]=x);sy();const q=ev();if(q>=cur||rnd()<Math.exp((q-cur)*2.3/T))cur=q;else{und.forEach((x,i)=>K[i]=x);sy()}}
      if(cur>bs){bs=cur;bA=A.slice();bB=B.slice()}}
    return{s:bs,A:bA,B:bB,per}};
  const goal=L.mean*(N-3)*1.09;let rs=[];
  if(ty==='bifid'){let ps=o.per!==undefined&&o.per!==''&&o.per!==null?[+o.per]:[0,...range(13).map(x=>x+3)].filter(p=>p<N/2);const RB=o.RS||(ps.length>1?(o.fast?1:3):6);
    bif:for(let r=0;r<RB;r++)for(let i=0;i<ps.length;i++){const p=ps[i],nm=`Бифид, период ${p||'весь текст'}, заход ${r+1}`;const z=run(p,o.its||(p?80000:160000),nm,(r+i/ps.length)/RB,(r+(i+1)/ps.length)/RB);rs.push(z);if(z.s>goal)break bif}}
  else{const RS=o.RS||(o.fast?2:two?10:8),its=o.its||(two?600000:700000);for(let r=0;r<RS;r++){const z=run(0,its,`Отжиг: запуск ${r+1} из ${RS}`,r/RS,(r+1)/RS);rs.push(z);if(z.s>goal)break}}
  rs.sort((a,b)=>b.s-a.s);const nm=X.by[ty].n,ks=K=>K.map(i=>AL[i]).join('');
  return fin(rs.slice(0,3).map(r=>{const p={key:ks(r.A),sq};if(two)p.k2=ks(r.B);if(ty==='bifid')p.n=r.per;if(ty==='twosq')p.o='v';return mk(`${nm}${ty==='bifid'?', период '+(r.per||'весь текст'):''}, таблица ${chunk(ks(r.A),w).join(' ')}${two?' и '+chunk(ks(r.B),w).join(' '):''}`,ty,p,X.run(ty,s,p),lfact(k)*(two?1.4:.8))}),3);
};
// ---- словарные ключи ----
const MY=('CICADA PRIME PRIMES PRIMUS INSTAR EMERGENCE DIVINITY LIBER GEMATRIA CIRCUMFERENCE FIRFUMFERENFE FIRFUMFERENCE TOTIENT WISDOM PILGRIM ENLIGHTENMENT INTELLIGENCE SHADOWS MOBIUS CABAL ANALOG AETHEREAL CARNAL OBSCURA MOURNFUL BUFFERS VOID KOAN PARABLE INTERCONNECTEDNESS WELCOME CONSUMPTION PRESERVATION ADHERENCE KEY SECRET CIPHER PASSWORD ENIGMA PUZZLE CODE CRYPTO VIGENERE LEMON FORTIFICATION KRYPTOS PALIMPSEST ABSCISSA MAYFLY AGRIPPA RUNES BLAKE MABINOGION THELEMA CROWLEY LAW SELF FREEDOM TRUTH FIBONACCI PI EULER '+
 'ЦИКАДА КЛЮЧ ТАЙНА ШИФР ПАРОЛЬ ЗАГАДКА СЕКРЕТ ПРОСТЫЕ ЧИСЛО ИСТИНА МУДРОСТЬ ПРОБУЖДЕНИЕ ДРУГ ДРУЖБА ПУТЬ РУНЫ СВОБОДА СВЕТ ТЕНЬ КНИГА ЛАБИРИНТ ВИЖЕНЕР ЭНИГМА').split(' ');
X.MYKEYS=MY;
const keysOf=(l,extra,n)=>{const L=X.lm(l),A=l==='ru'?/^[А-ЯЁ]+$/:/^[A-Z]+$/,r=[],seen=new Set();const add=(w,c)=>{w=w.toUpperCase();if(!A.test(w)||w.length<2||seen.has(w))return;seen.add(w);r.push([w,c])};
  const ex=(extra||'').split(/[\s,;]+/).filter(Boolean);for(const w of ex)add(w,1);for(const a of ex)for(const b of ex)if(a!==b)add(a+b,1.7);if(ex.length>1)add(ex.join(''),1.2);for(const w of MY)add(w,2);const hot=r.length;L.words.slice(0,n||1e9).forEach(w=>add(w,4.4));r.hot=hot;return r};
X.crackDict=(t,o={},tick=nop)=>{
  const l=lang(t,o.l),L=X.lm(l),types=o.types||['vig','beau','vbeau','autokey','keysub','column','playfair'],out=[],KS=keysOf(l,o.keys,o.n);
  const ab=l==='ru'?[[RU,'ru'],[RU32,'ru32']]:[[EN,'en']];
  for(const ty of types){const nm=X.by[ty].n;
    if(['vig','beau','vbeau','autokey','keysub'].includes(ty))for(const[A,ak]of ab){
      const cv=toL(A,L),full=X.idx(t,A),n=Math.min(full.length,90),c=full.slice(0,n),M=A.length,buf=new Uint8Array(n);if(n<4)continue;const best=[];let lim=-1e9;tick('Словарные ключи: '+nm,(types.indexOf(ty)+.2)/types.length);const map=toL(A,L);const cvt=[...A].map((_,i)=>map([i])[0]);
      for(const[w,cost]of KS){let v;const W=w;
        if(ty==='keysub'){const K=X.keyed(W,A);const iv=new Uint8Array(M);for(let i=0;i<M;i++)iv[A.indexOf(K[i])]=i;for(let i=0;i<n;i++)buf[i]=cvt[iv[c[i]]]}
        else{const k=[];for(const ch of W){const q=A.indexOf(ch);if(q>=0)k.push(q)}const m=k.length;if(!m||m>n&&n>12)continue;
          if(ty==='autokey'){const p=[];for(let i=0;i<n;i++){const q=mod(c[i]-(i<m?k[i]:p[i-m]),M);p.push(q);buf[i]=cvt[q]}}
          else for(let i=0,j=0;i<n;i++){const q=k[j];if(++j===m)j=0;let x=ty==='vig'?c[i]-q:ty==='beau'?q-c[i]:c[i]+q;x%=M;if(x<0)x+=M;buf[i]=cvt[x]}}
        const s=(n>3?Q(buf,L):0)-cost;if(best.length<40||s>lim){best.push([s,w,cost]);if(best.length>160){best.sort((a,b)=>b[0]-a[0]);best.length=40;lim=best[39][0]}}}
      best.sort((a,b)=>b[0]-a[0]);for(const[,w,cost]of best.slice(0,40)){const p={key:w,abc:ak};if(ty==='autokey')p.m='p';try{out.push(mk(`${nm}, ключ ${w}`,ty,p,X.run(ty,t,p),cost))}catch{}}}
    else{const A=l==='ru'?RU:EN,s=X.only(t,A),best=[];if(s.length<8||s.length>3000)continue;const it=KS.filter(k=>k[0].length<=(ty==='column'?15:20)&&k[0].length>2);const sh=ty==='column'||ty==='block'?s:s.slice(0,80);const dn=new Set();
      const pp=ty==='playfair'||ty==='bifid'?{sq:l==='ru'?'r8':'5'}:{};const step=s.length>400&&ty==='column'?4:1;
      for(let i=0;i<it.length;i++){if(i%2000===0)tick('Словарные ключи: '+nm,(types.indexOf(ty)+i/it.length)/types.length);if(i>=KS.hot&&i%step)continue;const[w,cost]=it[i];if(ty==='column'){const o=X.ord(w).join();if(dn.has(o))continue;dn.add(o)}let r;try{r=X.run(ty,sh,{...pp,key:w,...(o.p||{})})}catch{continue}best.push([X.quad(X.lidx(r.slice(0,80),L),L)*Math.min(77,r.length-3)-cost,w,cost])}
      best.sort((a,b)=>b[0]-a[0]);for(const[,w,cost]of best.slice(0,20)){const p={...pp,key:w,...(o.p||{})};out.push(mk(`${nm}, ключ ${w}`,ty,p,X.run(ty,s,p),cost))}}
  }
  return fin(out);
};
// ---- XOR ----
let LB=null;const byteLM=()=>{if(LB)return LB;const en=X.lm('en'),ru=X.lm('ru'),mkT=f=>{const a=new Float32Array(256);for(let i=0;i<256;i++)a[i]=lg(f(i))+2.408;return a};
  const asc=i=>i===32?.17:i===10||i===13?.004:i>47&&i<58?.004:',.\'"!?-:;()'.includes(String.fromCharCode(i))?.005:i>32&&i<127?.0008:i===9?.0005:i<32||i===127?1e-6:5e-6;
  const e=i=>i>96&&i<123?.72*en.u[i-97]:i>64&&i<91?.07*en.u[i-65]+.0003:asc(i);
  const E=i=>i>64&&i<91?.72*en.u[i-65]:i>96&&i<123?.03*en.u[i-97]+.0003:asc(i);
  const u8=new Float64Array(256);for(let i=0;i<256;i++)u8[i]=asc(i)*.55;RU32.split('').forEach((c,j)=>{for(const[ch,k]of[[c.toLowerCase(),.93],[c,.07]]){const b=X.s2b(ch);u8[b[0]]+=.45*ru.u[j]*k;u8[b[1]]+=.45*ru.u[j]*k}});
  const cp=new Float64Array(256);for(let i=0;i<256;i++)cp[i]=i<128?asc(i):1e-6;RU32.split('').forEach((c,j)=>{cp[0xE0+j]+=.75*ru.u[j];cp[0xC0+j]+=.06*ru.u[j]+.0002});
  return LB=[mkT(e),mkT(E),mkT(i=>u8[i]+1e-7),mkT(i=>cp[i])]};
X.byteEv=b=>{const T=byteLM();return Math.max(...T.map(l=>{let s=0;for(const x of b)s+=l[x];return s}))};
X.crackXor=(b,o={},tick=nop)=>{
  if(b.length<4)throw Error('Нужно хотя бы 4 байта');const N=Math.min(b.length,4000),T=byteLM(),R=[];const hi=Math.min(o.max||40,Math.max(1,N>>1));
  for(let li=0;li<4;li++){const l=T[li];tick('XOR с повторяющимся ключом',li/4);for(let m=1;m<=hi;m++){let s=0;const key=[];for(let j=0;j<m;j++){let bs=-1e9,bk=0;const h=new Uint16Array(256);let c=0;for(let i=j;i<N;i+=m){h[b[i]]++;c++}const nz=[];for(let i=0;i<256;i++)if(h[i])nz.push(i);for(let k=0;k<256;k++){let q=0;for(const x of nz)q+=h[x]*l[x^k];if(k>31&&k<127)q+=.3;if(q>bs){bs=q;bk=k}}s+=bs;key.push(bk)}R.push({m,key,s:s-m*2.408,li})}}
  R.sort((a,b)=>b.s-a.s);const seen=new Set(),out=[];
  for(const r of R.slice(0,16)){let k=r.key;for(let m=1;m<=k.length>>1;m++)if(k.length%m===0&&k.every((x,i)=>x===k[i%m])){k=k.slice(0,m);break}const id=k.join();if(seen.has(id))continue;seen.add(id);const d=b.map((x,i)=>x^k[i%k.length]),pr=k.every(x=>x>31&&x<127);const cs=r.li===3?'cp1251':'utf8',tx=X.outb(Array.from(d),cs);if(/^[0-9a-f ]+$/.test(tx)&&!pr&&r.s<0)continue;
    out.push({l:`XOR, ключ ${pr?'«'+X.b2s(k)+'»':'0x'+X.hex(k)}`,id:'xor',p:{key:pr?X.b2s(k):X.hex(k),kf:pr?'txt':'hex',in:'auto'},t:tx,ev:r.s+k.length*2.408,c:k.length*2.408,s:r.s,key:k})}
  return top(out)};
// ---- Хилл без ключа ----
X.crackHill=(t,o={},tick=nop)=>{const l=lang(t,o.l),L=X.lm(l),out=[];
  for(const[A,ak]of l==='ru'?[[RU,'ru'],[RU32,'ru32']]:[[EN,'en']]){const M=A.length,cv=toL(A,L),ul=Float32Array.from(cv(range(M)),x=>L.ul[x]),mapA=cv(range(M)),c=X.idx(t,A);
    for(const n of o.n?[+o.n]:[2,3]){const N=Math.min(c.length-c.length%n,240);if(N<n*8)continue;tick(`Хилл ${n}×${n}`,n===2?.1:.5);const rows=[],tot=M**n;
      for(let v=1;v<tot;v++){const r=[];let q=v;for(let i=0;i<n;i++){r.push(q%M);q=q/M|0}let s=0;for(let i=0;i<N;i+=n){let x=0;for(let j=0;j<n;j++)x+=r[j]*c[i+j];s+=ul[x%M]}rows.push([s,r])}
      rows.sort((a,b)=>b[0]-a[0]);const R=rows.slice(0,n===2?90:44).map(([,r])=>{const a=new Uint8Array(N/n);for(let i=0,k=0;i<N;i+=n,k++){let x=0;for(let j=0;j<n;j++)x+=r[j]*c[i+j];a[k]=mapA[x%M]}return{r,a}});
      const buf=new Uint8Array(N),best=[];const go=(d,ch)=>{if(d===n){const s=Q(buf,L);best.push([s,ch.map(i=>R[i].r)]);if(best.length>400){best.sort((a,b)=>b[0]-a[0]);best.length=60}return}for(let i=0;i<R.length;i++){if(ch.includes(i))continue;const a=R[i].a;for(let k=0,p=d;p<N;p+=n,k++)buf[p]=a[k];go(d+1,[...ch,i])}};go(0,[]);best.sort((a,b)=>b[0]-a[0]);
      let got=0;for(const[,I]of best){if(got>7)break;let K;try{K=X.minv(I,M)}catch{continue}got++;const kt=K.flat(),key=kt.map(x=>A[x]).join('');const p={key,m:'col',abc:ak};out.push(mk(`Хилл ${n}×${n}, матрица ${key} (${kt.join(' ')})`,'hill',p,X.run('hill',t,p),n*n*lg(M)*.9))}}}
  return fin(out)};
// ---- Энигма ----
X.crackEnigma=(t,o={},tick=nop)=>{
  const s=X.only(t,EN),c=X.idx(s,EN),L=X.lm('en'),n=Math.min(c.length,o.pb?160:70);if(c.length<25)throw Error('Нужно хотя бы 25 букв');
  const F={I:['EKMFLGDQVZNTOWYHXUSPAIBRCJ','Q'],II:['AJDKSIRUXBLHWTMCQGZNPYFVOE','E'],III:['BDFHJLCPRTXVZNYEIWGAKMUSQO','V'],IV:['ESOVPZJAYQUIRHXLNFTGKDCMWB','J'],V:['VZBRGITYUPSDNHLXAWMJQOFECK','Z']},RF={B:'YRUHQSLDPXNGOKMIEBFZCWVJAT',C:'FVPJIAOYEDRZXWGCTKUQSBNMHL'};
  const nm=Object.keys(F).slice(0,o.rot==='3'?3:5),W=nm.map(k=>{const f=X.idx(F[k][0],EN),b=[];f.forEach((v,i)=>b[v]=i);const g=new Uint8Array(676),h=new Uint8Array(676);for(let q=0;q<26;q++)for(let i=0;i<26;i++){g[q*26+i]=mod(f[(i+q)%26]-q,26);h[q*26+i]=mod(b[(i+q)%26]-q,26)}return{g,h,n:EN.indexOf(F[k][1])}});
  const orders=perms(range(nm.length)).map(a=>a.slice(0,3).join()).filter((x,i,a)=>a.indexOf(x)===i).map(x=>x.split(',').map(Number)),refs=o.ref&&o.ref!=='any'?[o.ref]:['B'];const buf=new Uint8Array(c.length),res=[];
  const run=(O,R,a,b,d,ga,gb,gd,N,pb)=>{const A=W[O[0]],B=W[O[1]],D=W[O[2]];for(let i=0;i<N;i++){if(b===B.n){a=(a+1)%26;b=(b+1)%26}else if(d===D.n)b=(b+1)%26;d=(d+1)%26;const x=(a+26-ga)%26*26,y=(b+26-gb)%26*26,z=(d+26-gd)%26*26;let v=pb?pb[c[i]]:c[i];v=R[A.g[x+B.g[y+D.g[z+v]]]];v=D.h[z+B.h[y+A.h[x+v]]];buf[i]=pb?pb[v]:v}};
  const sub=new Uint8Array(n),ioc=N=>{const f=new Uint16Array(26);for(let i=0;i<N;i++)f[buf[i]]++;let q=0;for(const x of f)q+=x*(x-1);return q},qs=N=>Q(buf.subarray(0,N),L);
  let lim=-1e9;refs.forEach((rf,ri_)=>{const R=Uint8Array.from(X.idx(RF[rf],EN));orders.forEach((O,oi)=>{tick(`Энигма: роторы ${O.map(i=>nm[i]).join(' ')}, рефлектор ${rf}`,(ri_*orders.length+oi)/refs.length/orders.length*.8);
    for(let a=0;a<26;a++)for(let b=0;b<26;b++)for(let d=0;d<26;d++){run(O,R,a,b,d,0,0,0,n);const q=o.pb?ioc(n):qs(n);if(q>lim){res.push([q,rf,O,a,b,d]);if(res.length>900){res.sort((x,y)=>y[0]-x[0]);res.length=300;lim=res[299][0]}}}})});
  res.sort((x,y)=>y[0]-x[0]);const N=Math.min(c.length,250),out=[];
  res.slice(0,o.pb?120:300).forEach((r,k)=>{if(k%20===0)tick('Энигма: подбор колец',.8+k/300*.2);const[,rf,O,a,b,d]=r,R=Uint8Array.from(X.idx(RF[rf],EN));let best=null;
    const tryR=(gb,gd,pb)=>{run(O,R,a,(b+gb)%26,(d+gd)%26,0,gb,gd,N,pb);const q=o.pb&&!pb?ioc(N):qs(N);if(!best||q>best.q)best={q,gb,gd}};for(let g=0;g<26;g++)tryR(0,g);const g0=best.gd;for(let g=0;g<26;g++)tryR(g,g0);out.push({...best,rf,O,a,b,d})});
  out.sort((x,y)=>y.q-x.q);
  const f=(o.pb?out.slice(0,24):out.slice(0,6)).map((r,ix)=>{const R=Uint8Array.from(X.idx(RF[r.rf],EN));let pb=null,pl='';if(o.pb){tick('Энигма: коммутационная панель',.95);pb=range(26);const ev=()=>{run(r.O,R,r.a,(r.b+r.gb)%26,(r.d+r.gd)%26,0,r.gb,r.gd,N,pb);return ev.m?qs(N):ioc(N)};for(const m of[0,1]){ev.m=m;let s=ev(),imp=true,z=0;while(imp&&z++<8){imp=false;for(let i=0;i<26;i++)for(let j=i+1;j<26;j++){const o0=pb.slice(),a=pb[i],b=pb[j];if(a===j){pb[i]=i;pb[j]=j}else{pb[a]=a;pb[b]=b;pb[i]=j;pb[j]=i}const q=ev();if(q>s+1e-6){s=q;imp=true}else pb=o0}}r.q=s}pl=pb.map((x,i)=>x>i?EN[i]+EN[x]:'').filter(Boolean).join(' ')}
    const C=x=>EN[x%26],p={r:r.O.map(i=>nm[i]).join(' '),ref:r.rf,ring:'A'+C(r.gb)+C(r.gd),pos:C(r.a)+C(r.b+r.gb)+C(r.d+r.gd),pb:pl};return mk(`Энигма: ${p.r}, рефлектор ${p.ref}, кольца ${p.ring}, старт ${p.pos}${pl?', панель '+pl:''}`,'enigma',p,X.run('enigma',s,p),o.pb?14:7.5)});
  return fin(f,4)};
// ---- руны ----
// Луч: ключ может не сдвигаться на рунах ᚠ, которые в открытом тексте тоже ᚠ
const T3=L=>{if(L.t3)return L.t3;const n=L.n,a=new Float32Array(n*n*n);for(let i=0;i<a.length;i++){let s=0;for(let j=0;j<n;j++)s+=10**L.q[i*n+j];a[i]=lg(s)}return L.t3=a};
const gemBeam=(c,ks,dec,L,wd,m)=>{const n=L.n,q=L.q,t3=T3(L);let B=[{s:0,k:0,h:[],a:0,b:0,d:0,sk:null}];
  for(let i=0;i<c.length;i++){const N=new Map();const add=(b,r,k,skp)=>{let s=b.s;if(i>2){const x=(b.a*n+b.b)*n+b.d;s+=q[x*n+r]-t3[x]}else s+=L.ul[r];if(skp)s-=.5;const id=(m?k%m:k)*24389+(b.b*n+b.d)*n+r,o=N.get(id);if(!o||o.s<s)N.set(id,{s,k,a:b.b,b:b.d,d:r,up:b,r,sk:skp?i:-1})};
    for(const b of B){add(b,dec(c[i],ks(b.k)),b.k+1,false);if(c[i]===0)add(b,0,b.k,true)}
    B=[...N.values()];if(B.length>wd){B.sort((x,y)=>y.s-x.s);B.length=wd}}
  B.sort((x,y)=>y.s-x.s);const r=[],sk=[];for(let b=B[0];b&&b.up;b=b.up){r.push(b.r);if(b.sk>=0)sk.push(b.sk+1)}return{s:B[0].s,a:r.reverse(),sk:sk.reverse()}};
const GD={vig:(c,k)=>(c-k+29)%29,add:(c,k)=>(c+k)%29,beau:(c,k)=>(k-c+29)%29};
X.crackGem=(t,o={},tick=nop)=>{
  const a=X.g2i(t),c=a.filter(x=>typeof x==='number'),n=c.length;if(n<3)throw Error('Нет рун. Вставьте текст рунами ᚠᚢᚦ или их латинской записью');const L=X.lm('gem'),out=[],nl=n*lg(29);
  const push=(l,p,cost)=>{const r=X.run('gemv',t,{o:'lat',...p});out.push(mk(l,'gemv',p,r,cost))};
  push('Прямое чтение',{m:'shift',n:0},0);for(let k=0;k<29;k++){if(k)push('Сдвиг '+k,{m:'shift',n:k},1.6);push('Атбаш'+(k?', сдвиг '+k:''),{m:'atb',n:k},k?1.7:.4)}
  const rn=X.rev(X.only(t.toUpperCase(),X.GEM.r.join('')));if(rn){for(const p of[{m:'shift',n:0},{m:'atb',n:0}])out.push(mk('Задом наперёд'+(p.m==='atb'?' и атбаш':''),'gemv',p,X.run('gemv',rn,{o:'lat',...p}),1.5))}
  // ряды чисел с пропусками ᚠ
  const pr=X.primes(n+400);const S={tot:[x=>(pr[x]-1)%29,'vig','Вычесть φ(простых)'],totadd:[x=>(pr[x]-1)%29,'add','Прибавить φ(простых)'],prime:[x=>pr[x]%29,'vig','Вычесть простые']};
  for(const k in S){tick('Руны: ряды простых',.1);const[f,d,nm]=S[k];const b=gemBeam(c.slice(0,1500),f,GD[d],L,120,0);push(nm+(b.sk.length?', пропуски ᚠ: '+b.sk.join(' '):''),{m:k,skip:b.sk.join(' ')},1+b.sk.length*.5);push(nm,{m:k},1)}
  // словарные ключи
  const seen=new Set(),ks=[];for(const[w,cost]of keysOf('en',o.keys)){const k=X.g2i(w).filter(x=>typeof x==='number'),id=k.join();if(k.length<2||seen.has(id))continue;seen.add(id);ks.push([w,cost,k])}
  const nn=Math.min(n,48),cc=c.slice(0,nn),best=[];let lim=-1e9;ks.forEach(([w,cost,k],i)=>{if(i%800===0)tick('Руны: словарные ключи',.15+.35*i/ks.length);for(const m of['vig','add','beau']){const d=GD[m];let q=0;
      // быстрая оценка: без ветвления до первой ᚠ, дальше лучом
      const b=c.indexOf(0)<0||c.indexOf(0)>=nn?null:1;if(!b){const z=[];for(let j=0;j<nn;j++)z.push(d(cc[j],k[j%k.length]));q=Q(z,L)-(nn>3?Q3(z,L):0)}else q=gemBeam(cc,x=>k[x%k.length],d,L,5,k.length).s;
      q-=cost;if(best.length<30||q>lim){best.push([q,w,k,m,cost]);if(best.length>120){best.sort((x,y)=>y[0]-x[0]);best.length=30;lim=best[29][0]}}}});
  best.sort((x,y)=>y[0]-x[0]);const MN={vig:'вычесть ключ',add:'прибавить ключ',beau:'ключ минус руна'};
  for(const[,w,k,m,cost]of best.slice(0,30)){const b=gemBeam(c.slice(0,1500),x=>k[x%k.length],GD[m],L,80,k.length);push(`Ключ ${w} (${MN[m]})${b.sk.length?', пропуски ᚠ: '+b.sk.join(' '):''}`,{m,key:w,skip:b.sk.join(' ')},cost+.5+b.sk.length*.5);if(b.sk.length)push(`Ключ ${w} (${MN[m]})`,{m,key:w},cost+.5)}
  // неизвестный ключ, без пропусков
  if(n>=40){const N=Math.min(n,600),ix=c.slice(0,N),hi=Math.min(o.max||20,Math.floor(N/4));for(const m of['vig','beau']){const R=[];for(let k=1;k<=hi;k++){tick('Руны: период '+k,.55+(m==='beau'?.22:0)+.22*k/hi);const V=colText(ix,k).map(cl=>range(29).map(q=>Uint8Array.from(cl,x=>GD[m](x,q))));const b=cols(V,N,L,o.fast?2:4);R.push([b.s-k*1.46,b.k])}R.sort((x,y)=>y[0]-x[0]);for(const[,k]of R.slice(0,2)){let q=k;for(let z=1;z<=k.length>>1;z++)if(k.length%z===0&&k.every((x,i)=>x===k[i%z])){q=k.slice(0,z);break}const w=q.map(x=>X.GEM.l[x]).join('');push(`Подобран ключ ${w} (${q.join(' ')}), ${MN[m]}`,{m,key:q.join(' ')},q.length*1.46*.8+1)}}}
  return fin(out)};
const Q3=(a,L)=>{const n=L.n,t3=T3(L);let s=0;for(let i=3;i<a.length;i++)s+=t3[(a[i-3]*n+a[i-2])*n+a[i-1]];return s};

// ---- текст из кодов без разделителей (Морзе, числа подряд, фибоначчиева запись) ----
// codes: [[код, номер буквы]]
X.codeViterbi=(s,codes,L,wd=400)=>{const n=L.n,t3=T3(L),q=L.q,by=new Map();let mx=0;for(const[c,i]of codes){if(!by.has(c))by.set(c,[]);by.get(c).push(i);mx=Math.max(mx,c.length)}const N=s.length,B=Array.from({length:N+1},()=>null);B[0]=new Map([[-1,{s:0,a:0,b:0,d:0,c:0,up:null,r:-1}]]);
  for(let p=0;p<N;p++){if(!B[p])continue;let st=[...B[p].values()];if(st.length>wd){st.sort((x,y)=>y.s-x.s);st.length=wd}
    for(let k=1;k<=mx&&p+k<=N;k++){const ls=by.get(s.substr(p,k));if(!ls)continue;const M=B[p+k]||(B[p+k]=new Map());for(const b of st)for(const r of ls){const x=(b.a*n+b.b)*n+b.d;const v=b.s+(b.c>2?q[x*n+r]-t3[x]:L.ul[r]),id=(b.b*n+b.d)*n+r,o=M.get(id);if(!o||o.s<v)M.set(id,{s:v,a:b.b,b:b.d,d:r,c:b.c+1,up:b,r})}}B[p]=null}
  if(!B[N])return[];return[...B[N].values()].sort((x,y)=>y.s-x.s).slice(0,12).map(b=>{let o='',z=b;while(z.up){o=L.A[z.r]+o;z=z.up}return{t:o,s:b.s}})};
// то же по целым словам из словаря: Морзе и числа без пробелов читаются многими способами, слова отсекают лишние
X.wordViterbi=(s,codes,L,K=30)=>{const by=new Map(codes.map(([c,i])=>[i,c]).reverse()),tr=new Map(),N=s.length;let mx=0;
  for(const w of L.words){if(w.length===1&&!(L.n>26?'авикосуя':'ai').includes(w))continue;let k='';for(const c of w){const z=by.get(L.low.indexOf(c));if(!z||(k+=z).length>N){k='';break}}if(!k)continue;mx=Math.max(mx,k.length);const e=tr.get(k);e?e.push(w):tr.set(k,[w])}
  const B=Array.from({length:N+1},()=>[]);B[0]=[{s:0,w:'',up:null}];const cut=(M,k)=>{M.sort((x,y)=>y.s-x.s);if(M.length>k)M.length=k;return M};
  for(let p=0;p<N;p++){if(!B[p].length)continue;const F=cut(B[p],K);for(let k=1;k<=mx&&p+k<=N;k++){const ws=tr.get(s.substr(p,k));if(!ws)continue;const M=B[p+k];for(const up of F)for(const w of ws)M.push({s:up.s+L.lp.get(w),w,up});if(M.length>400)cut(M,K)}}
  return cut(B[N],K).map(b=>{const r=[];for(let z=b;z.up;z=z.up)r.unshift(z.w);return{t:r.join(' ').toUpperCase(),s:b.s}})};
X.crackGlue=(t,o={},tick=nop)=>{ // слитная запись
  const out=[];const m=X.morseBits?.(t);const s=t.replace(/[\s/|]/g,'');const u=X.uniq([...s].join(''));
  for(const l of o.l&&o.l!=='auto'?[o.l]:['en','ru']){const L=X.lm(l);
    const go=(str,codes,nm)=>{tick(nm+' без пробелов',.5);const nl=`${nm} без разделителей, ${l==='ru'?'русский':'английский'}`,W=str.length<1500?X.wordViterbi(str,codes,L):[],e0=W.length?evOf(W[0].t):0;for(const r of W)out.push(mk(nl+', по словам',null,null,r.t,str.length*.16+1,e0+r.s-W[0].s));for(const r of X.codeViterbi(str,codes,L).slice(0,6))out.push(mk(`${nm} без разделителей, ${l==='ru'?'русский':'английский'}`,null,null,r.t,str.length*.16+1))};
    const g=s.replace(/[·•∙●*•]/g,'.').replace(/[—–−_]/g,'-');
    const mc=[...X.MORSE[l]].filter(([c])=>L.A.includes(c)).map(([c,k])=>[k,L.A.indexOf(c)]);
    if(/^[.-]+$/.test(g)&&g.length>3){go(g,mc,'Морзе')}
    else if(u.length===2&&s.length>3){for(const z of[0,1])go([...s].map(c=>c===u[z]?'.':'-').join(''),mc,`Морзе (${u[z]} = точка)`);const Fb=[1,2,3,5,8,13,21,34];const fc=k=>{let r='';let i=Fb.findLastIndex(f=>f<=k);for(;i>=0;i--)if(Fb[i]<=k){k-=Fb[i];r='1'+r}else r='0'+r;return r+'1'};if(/^[01]+$/.test(s))go(s,[...L.A].map((_,i)=>[fc(i+1),i]),'Код Фибоначчи')}
    if(/^\d+$/.test(s)&&u.length>2){const RA=l==='ru'?RU:EN;go(s,[...RA].map((c,i)=>[String(i+1),L.A.indexOf(c==='Ё'?'Е':c)]),'Номера букв');if(l==='en')go(s,[...'ETAOINSHR'].length?[...EN].map((c,i)=>[String(i),i]):[],'Номера букв с нуля');
      go(s,(l==='en'?['','ABC','DEF','GHI','JKL','MNO','PQRS','TUV','WXYZ']:['','АБВГ','ДЕЖЗ','ИЙКЛ','МНОП','РСТУ','ФХЦЧ','ШЩЪЫ','ЬЭЮЯ']).flatMap((g,i)=>[...g].map((c,j)=>[String(i+1).repeat(j+1),L.A.indexOf(c)])).filter(x=>x[1]>=0),'Кнопочный телефон')}}
  return fin(out)};
// ---- слова ----
const vec=(s,L)=>{const v=new Uint8Array(L.n);let k=0;for(const c of s){const i=L.low.indexOf(c);if(i>=0){v[i]++;k++}}v.k=k;return v};
X.anagram=(t,o={})=>{const l=lang(t,o.l),L=X.lm(l),s=(l==='ru'?t.toLowerCase().replace(/ё/g,'е'):t.toLowerCase()).replace(/[^a-zа-я]/g,''),V=vec(s,L),n=V.k,mw=o.words||3,res=[];if(!n)throw Error('Впишите буквы');if(n>30)throw Error('Не больше 30 букв');
  const cand=[];for(const w of L.words){if(w.length>n||w.length===1&&!(l==='ru'?'авикосуя':'ai').includes(w))continue;const v=vec(w,L);let ok=v.k===w.length;for(let i=0;i<L.n&&ok;i++)if(v[i]>V[i])ok=false;if(ok)cand.push([w,v,L.lp.get(w)])}
  cand.sort((a,b)=>b[1].k-a[1].k||b[2]-a[2]);let cnt=0;const go=(R,left,st,ch,p)=>{if(!left){res.push([ch.join(' '),p]);return}if(ch.length>=mw)return;for(let i=st;i<cand.length&&cnt<3e6;i++){cnt++;const[w,v,q]=cand[i];if(w.length>left)continue;if(ch.length===mw-1&&w.length!==left){if(w.length<left)break;continue}let ok=true;for(let j=0;j<L.n;j++)if(v[j]>R[j]){ok=false;break}if(!ok)continue;const N=R.map((x,j)=>x-v[j]);go(N,left-w.length,i,[...ch,w],p+q)}};
  go(Array.from(V),n,0,[],0);return{full:res.sort((a,b)=>b[1]-a[1]).slice(0,200).map(x=>x[0]),part:cand.filter(c=>c[0].length>2).slice(0,120).map(c=>c[0])}};
X.mask=(m,o={})=>{const l=/[а-яё]/i.test(m)||o.l==='ru'?'ru':'en',L=X.lm(l);const q=m.toLowerCase().replace(/ё/g,'е').trim();
  // цифры: одинаковые цифры это одинаковые буквы; ? и _ любая буква; * любой кусок
  const seen={};let src='^',k=0;for(const c of q)if('?_.'.includes(c))src+='.';else if(c==='*')src+='.*';else if(/\d/.test(c)){if(seen[c])src+='\\'+seen[c];else{seen[c]=++k;src+='(.)'}}else if(L.low.includes(c))src+=c;src+='$';const re=new RegExp(src),r=[];for(const w of L.words)if(re.test(w)){const x=w.match(re).slice(1);if(new Set(x).size===x.length)r.push(w)}return r.sort((a,b)=>L.lp.get(b)-L.lp.get(a)).slice(0,300)};
X.patternOf=w=>{const m={};let k=0;return[...w.toUpperCase()].map(c=>m[c]??=++k).join('.')};
// ---- известное слово ----
X.crib=(t,crib,o={})=>{const l=lang(t,o.l),A=l==='ru'?RU:EN,L=X.lm(l),c=X.idx(t,A),w=X.idx(crib,A),M=A.length,cv=toL(A,L),out=[];if(w.length<2)throw Error('Известное слово должно быть хотя бы из двух букв того же алфавита');
  for(const ty of['vig','beau','vbeau'])for(let i=0;i+w.length<=c.length&&i<4000;i++){const k=w.map((p,j)=>mod(ty==='vig'?c[i+j]-p:ty==='beau'?c[i+j]+p:p-c[i+j],M));const s=k.map(x=>A[x]).join('');let per=0;for(let m=1;m<k.length&&!per;m++)if(k.every((x,j)=>x===k[j%m]))per=m;
    const v=cv(k),sc=(k.length>3?Q(v,L)/(k.length-3):v.reduce((a,x)=>a+L.ul[x],0)/k.length*3)+(per&&per<k.length?(k.length-per)*1.2:0)+(L.lp.has(s.toLowerCase().replace(/ё/g,'е'))?3:0);out.push({ty,at:i+1,key:s,per,s:sc,l:`${TN[ty]}, место ${i+1}: ключ …${s}…${per&&per<k.length?`, повтор через ${per}`:''}`})}
  return out.sort((a,b)=>b.s-a.s).slice(0,40)};
X.cribXor=(b,crib)=>{const w=X.s2b(crib),out=[];for(let i=0;i+w.length<=b.length&&i<20000;i++){const k=w.map((x,j)=>x^b[i+j]);if(!k.every(x=>x>31&&x<127))continue;const s=X.b2s(k);let per=0;for(let m=1;m<k.length&&!per;m++)if([...k].every((x,j)=>x===k[j%m]))per=m;out.push({at:i+1,key:s,s:X.byteEv(k)+(per&&per<k.length?8:0)})}return out.sort((a,b)=>b.s-a.s).slice(0,40)};

// ---- авторазбор: сам находит цепочку кодировок и простых шифров ----
const CL=[[/^[01\s]+$/,3],[/^[.\-\s/|]+$/,5],[/^[\d\s.,;:-]+$/,14],[/^[0-9a-f\s]+$/i,18],[/^[A-Z2-7\s]+=*\s*$/,34],[/^[A-Za-z\s]+$/,54],[/^[A-Za-z0-9+/=\s_-]+$/,68]];
const charEv=t=>{let k=100;for(const[re,n]of CL)if(re.test(t)){k=n;break}return Math.min(14,[...t].length*lg(256/k))};
X.notes=t=>{const T=t.trim(),r=[];let m;
  if(m=T.match(/\b(?:https?:\/\/|www\.)[^\s"'<>]+/i))r.push(['Ссылка: '+m[0],8]);if(m=T.match(/\b([a-z2-7]{56}|[a-z2-7]{16})\.onion\b/i))r.push(['Адрес в сети Tor: '+m[0]+' (открывается в Tor Browser)',9]);else if(/^[a-z2-7]{56}$/i.test(T)&&/[2-7]/.test(T))r.push(['56 знаков base32: так выглядит адрес .onion',3]);
  if(m=T.match(/\b[a-z0-9_]{2,12}\{[^{}]{3,}\}/i))r.push(['Флаг: '+m[0],7]);if(m=T.match(/\b[\w.+-]+@[\w-]+\.[a-z]{2,}\b/i))r.push(['Адрес почты: '+m[0],6]);
  if(m=T.match(/\b[\w-]+\.(?:com|org|net|ru|io|me|gg|co|xyz|info)\b(?:\/\S*)?/i))if(!r.length)r.push(['Похоже на адрес сайта: '+m[0],4]);
  if(/^[0-9a-f]+$/i.test(T)){const h={32:'MD5 (или NTLM, MD4)',40:'SHA-1 (или RIPEMD-160, отпечаток PGP)',56:'SHA-224',64:'SHA-256 (или ключ, txid)',96:'SHA-384',128:'SHA-512 (или Whirlpool)'}[T.length];if(h)r.push([`По длине это хеш ${h}. Хеш не расшифровывают, а подбирают: вкладка «Ключи»`,0])}
  if(/^\$2[aby]\$/.test(T))r.push(['Хеш bcrypt',0]);if(/^\$[156]\$/.test(T))r.push(['Хеш пароля из /etc/shadow',0]);if(/^U2FsdGVk/.test(T))r.push(['Зашифровано OpenSSL или CryptoJS: нужен пароль, вкладка «Ключи»',3]);
  if(/-----BEGIN PGP/.test(T))r.push(['Блок PGP: вкладка «Ключи»',5]);if(/-----BEGIN /.test(T)&&!/PGP/.test(T))r.push(['Ключ или сертификат в формате PEM',5]);
  try{for(const g of X.geo(T).slice(0,1))r.push([`Координаты: ${g.lat.toFixed(5)}, ${g.lon.toFixed(5)} (${g.n})`,/[.°]\d|[NSEWСЮЗВ°]/.test(T)?4:1])}catch{}
  if(/^1[0-9]{9}$/.test(T))r.push(['Похоже на время Unix: '+new Date(+T*1000).toISOString().slice(0,19).replace('T',' ')+' UTC',2]);
  if(/^(97[89])?\d{9}[\dXx]$/.test(T.replace(/-/g,''))&&/^97[89]|-/.test(T))r.push(['Похоже на ISBN: номер книги',3]);
  if(/^(?:\d{1,3}\.){3}\d{1,3}$/.test(T))r.push(['IP-адрес',3]);if(/^(\d+\s*[-:.,/ ]\s*\d+\s*[-:.,/ ]\s*\d+[\s;,]*){4,}$/.test(T))r.push(['Тройки чисел: возможно, книжный шифр (страница, строка, слово)',0]);
  if(/^[ADFGX\s]+$/.test(T)&&T.length>9)r.push(['Только буквы A D F G X: шифр ADFGX',0]);else if(/^[ADFGVX\s]+$/.test(T)&&T.length>9)r.push(['Только буквы A D F G V X: шифр ADFGVX',0]);
  if(/^[\u16A0-\u16F8\s•·.\-:⁘⊹]+$/.test(T)&&/[\u16A0-\u16F8]/.test(T))r.push(['Руны: смотрите вкладку «Цикада»',0]);return r};
// Какие преобразования имеют смысл для такого текста: [шифр, параметры, цена, подпись?]
const guard=t=>{const T=t.trim(),S=T.replace(/\s+/g,''),n=S.length,r=[],add=(id,p,c,l)=>r.push([id,p||{},c,l]);if(n<2)return r;const U=[...new Set([...S])],u=U.length;
  if(X.ZW&&(t.match(X.ZW)||[]).length>3||/[\u{e0020}-\u{e007e}]/u.test(t))add('zerow',{},.3);
  if(/[ \t]{4,}(\n|$)/.test(t)||/^[ \t\n\r]+$/.test(t)&&t.length>7)add('spaces',{},.8);
  if(/^[.·•*∙●\-_–—−|/\\\s]+$/.test(T)&&/[.·•*∙●]/.test(T)&&/[-_–—−]/.test(T)){for(const l of['en','ru'])for(const swap of[false,true])add('morse',{lang:l,swap},(l==='ru'?.3:.2)+(swap?.8:0))}
  else if(u>1&&u<4&&!/^[\d\s]+$/.test(T)&&n>3){ // два неизвестных знака
    const sepd=/\s/.test(T);const f=[...U].map(c=>[S.split(c).length-1,c]).sort((a,b)=>b[0]-a[0]).map(x=>x[1]);
    if(u===2||sepd){for(const[a,b]of[[f[0],f[1]],[f[1],f[0]]]){const z=[...T].map(c=>c===a?'.':c===b?'-':/\s/.test(c)?c:'/').join('');r.push(['=',z,.5,`«${a}» = точка, «${b}» = тире`])}
      if(u===2)for(const[a,b]of[[f[0],f[1]],[f[1],f[0]]])r.push(['=',[...T].map(c=>c===a?'0':c===b?'1':c).join(''),.5,`«${a}» = 0, «${b}» = 1`])}}
  if(/^[01\s,;|]+$/.test(T)&&n>4){for(const inv of[false,true]){const c=inv?.8:.2;for(const b of['8','7','5','6','16'])if(n>=+b&&(n%+b===0||b==='7'||b==='8'&&n>40))add('bin',{bits:b,inv},c+(b==='8'?0:b==='7'?.4:1));add('bin',{bits:'8',inv,rev:true},c+.8);if(n%5===0){for(const v of['26','24'])add('bacon',{v,how:'two',inv},c+.7);for(const v of['ita2','mtk2'])for(const rev of[false,true])if(!inv)add('baudot',{v,rev},.9)}}if(n%16===0)for(const ieee of[false,true])add('manch',{ieee},1.6);if(!/\s/.test(T)||n<60)add('morsebits',{},1);
    if(!/\s/.test(T)&&n>=9){const q=Math.sqrt(n);if(q%1===0)r.push(['!',null,0,`Знаков ровно ${q}×${q}: может быть QR-код или картинка из точек`])}}
  if(/^[ABab\s]+$/.test(T)&&n%5===0)for(const v of['26','24'])for(const inv of[false,true])add('bacon',{v,how:'two',inv},.5+(inv?.5:0));
  if(/[a-z][A-Z]/.test(T)&&/[a-z]{2}/.test(T)&&(T.match(/[A-Za-z]/g)||[]).length>19&&/\s/.test(T))for(const v of['26','24'])for(const inv of[false,true])add('bacon',{v,how:'case',inv},1.2);
  const N=/^[\d\s,.;:|/\-–()[\]]+$/.test(T)?T.match(/\d+/g):null;
  if(N&&!/^[01\s]+$/.test(T)){const V=N.map(Number),k=N.length,mx=Math.max(...V),mn=Math.min(...V),all=N.join('');
    if(k>1&&mx<256&&mx>31)add('dec',{},.3);if(k===1&&n>8){const g=[];let i=0;while(i<all.length){const w=all[i]==='1'?3:2;g.push(all.substr(i,w));i+=w}if(g.every(x=>+x>31&&+x<127))r.push(['=',g.join(' '),.9,'Коды ASCII без пробелов'])}
    if(k>1&&mx<34){for(const abc of['en','ru','ru32'])for(const from of[1,0])for(const back of[false,true])if(mx-from<{en:26,ru:33,ru32:32}[abc]&&mn>=from)add('a1z26',{abc,from,back},(abc==='en'?.3:.5)+(from?0:.5)+(back?.9:0))}
    if(k>1&&N.every(x=>/^[0-7]{2,3}$/.test(x))&&mx>37)add('oct',{},.6);
    if(all.length%2===0&&all.length>3&&(k===1||N.every(x=>x.length%2===0||x.length===1))){const d=[...all].map(Number),hi=Math.max(...d),lo=Math.min(...d);const P=[];if(hi<6&&lo>0)P.push(['5',1],['k5',1]);if(hi<5)P.push(['5',0]);if(hi<7&&lo>0)P.push(['6',1],['r6',1],['r5',1]);if(hi<6)P.push(['6',0],['r6',0]);if(hi<9&&lo>0)P.push(['r8',1]);for(const[sq,from]of P)for(const sw of[false,true])add('polyb',{sq,from,sw},(sq==='5'?.5:.9)+(from?0:.4)+(sw?.4:0))}
    if(k>1&&N.every(x=>/^(\d)\1{0,4}$/.test(x))&&/[2-9]/.test(all))for(const lang of['en','ru'])add('multitap',{lang},.5);
    if(k>0&&/^[2-9 01]+$/.test(T)&&all.length<60&&N.some(x=>x.length>2&&!/^(\d)\1+$/.test(x)))for(const lang of['en','ru'])add('t9',{lang},1.5);
    if(k>2&&V.every(v=>X.GEM.p.includes(v)))r.push(['=',V.map(v=>X.GEM.r[X.GEM.p.indexOf(v)]).join(''),.3,'Простые числа Gematria Primus → руны']);
    if(k>2&&mx<119&&mn>0)add('elem',{},1.4);if(k===1&&n>11)for(const b of['10'])add('bignum',{b},1);
    if(/697|770|852|941/.test(T)&&/1209|1336|1477/.test(T))add('dtmf',{},.3);
    if(k>4&&mx>33){for(const M of[26,29,33])r.push(['=',V.map(v=>v%M).join(' '),1.3,`Остаток от деления на ${M}`])}}
  const hx=T.replace(/0x|\\x|[\s,;:]/gi,'');if(/^[0-9a-f]+$/i.test(hx)&&hx.length>3&&hx.length%2===0&&!/^[01\s]+$/.test(T)){const c=/[a-f]/i.test(hx)?.2:.9;add('hex',{},c);r.push(['=',X.rev(hx),1.2,'Прочитать задом наперёд'])}
  else if(/^[0-9a-f]+$/i.test(hx)&&hx.length>4&&/[a-f]/i.test(hx)&&/\d/.test(hx))add('bignum',{b:'16'},1);
  if(/^[A-Za-z0-9+/_\-=\s]+$/.test(T)&&n>7){const mix=(/[a-z]/.test(S)?1:0)+(/[A-Z]/.test(S)?1:0)+(/\d/.test(S)?1:0)+(/[+/=]/.test(S)?1:0),sp=/\S\s\S/.test(T)&&!/\S{20}/.test(T);
    const L=T.split(/\s+/);if(L.length>1&&L.slice(0,-1).some(x=>/=$/.test(x))&&L.every(x=>x.length>3&&x.length%4===0))r.push(['~b64',L,.4,'Base64 по кускам']);
    if(!sp&&mix>1){const c=/=$/.test(S)?.2:mix>2?.4:.9;if(n%4!==1||/=/.test(S))add('b64',{},c);const V=[['Задом наперёд',X.rev(S)],['ROT13',X.run('rot',S,{v:'13'})],['Атбаш',X.run('atbash',S,{abc:'en'})],['Регистр наоборот',[...S].map(c=>X.isUp?.(c)||c>='A'&&c<='Z'?c.toLowerCase():c.toUpperCase()).join('')]];for(const[l,v]of V)if(!/^=/.test(v))r.push(['>b64',v,c+1,l]);for(let k=1;k<26;k++)if(k!==13)r.push(['>b64',X.run('caesar',S,{n:k,abc:'en'}),c+2.2,'Цезарь −'+k])}
    if(/^[A-Z2-7]+=*$/i.test(S)&&(/^[^a-z]+$/.test(S)||/^[^A-Z]+$/.test(S))){const c=/=$/.test(S)?.2:/[2-7]/.test(S)?.4:1.2;add('b32',{v:'std'},c);r.push(['>b32',X.rev(S),c+1.1,'Задом наперёд'],['>b32',X.run('rot',S,{v:'13'}),c+1.1,'ROT13'])}
    if(/\d/.test(S)&&/^[0-9A-Z]+$/i.test(S))for(const v of['crock','hex','z'])add('b32',{v},1.7);
    if(!sp&&/^[1-9A-HJ-NP-Za-km-z]+$/.test(S)&&mix>1&&n<400){add('b58',{v:'btc'},.8);add('b58',{v:'flickr'},1.6)}
    if(!sp&&/^[0-9A-Za-z]+$/.test(S)&&n<400){for(const v of['62a','62b','62c'])if(mix>1)add('b62',{v},1.7);if(!/[a-z]/.test(S)||!/[A-Z]/.test(S))add('b62',{v:'36'},1.7)}}
  if(/^[!-~\s]+$/.test(T)&&n>4){const pu=(S.match(/[^A-Za-z0-9]/g)||[]).length/n;if(/^<~/.test(S))add('b85',{v:'a'},.1);else if(pu>.12){if(/^[!-uz\s]+$/.test(T))add('b85',{v:'a'},1);add('b85',{v:'z'},1.5);add('b91',{},1.4);add('b92',{},1.8);add('rot',{v:'47'},.9);if(/^[0-9A-Z $%*+\-./:]+$/.test(T))add('b45',{},.9)}else if(pu>.04&&/^[0-9A-Z $%*+\-./:]+$/.test(T))add('b45',{},1.2)}
  if(/^[\u{1F3F7}-\u{1F4F6}\s]+$/u.test(T))add('b100',{},.2);if(/%[0-9a-f]{2}/i.test(T))add('url',{},.1);if(/&(#x?[0-9a-f]+|[a-z]+);/i.test(T))add('html',{},.1);if(/\\u[0-9a-f]{4}|U\+[0-9a-f]{4}|\\u\{/i.test(T))add('uni',{},.1);if(/=[0-9A-F]{2}/.test(T)&&(T.match(/=[0-9A-F]{2}/g).length>2))add('qp',{},.3);if(/xn--/i.test(T))add('puny',{},.1);
  if(/^begin \d|^M[!-`]{60}$/m.test(T))add('uu',{},.3);if(/^eyJ/.test(S)&&/\./.test(S))add('jwt',{},.1);if(/[ÐÑÃÂРС][\u0080-\u04ff]/.test(T)&&!/^[а-яё\s.,!?-]+$/i.test(T)||/[\u00c0-\u00ff]{3}/.test(T))add('moji',{},.6);
  if(/[\u2800-\u28ff]/.test(T))for(const lang of['en','ru'])add('braille',{lang},.2);if(/[\u16A0-\u16F0]/.test(T))for(const id of['gem','futh'])add(id,{},id==='gem'?.2:.6);if((T.match(/[ᔑᓵ↸ᒷ⍑ꖎᒲᓭℸ⚍∷⨅]/g)||[]).length>2)add('sga',{},.2);if((T.match(/[\u261c-\u2653\u2700-\u2752\u25cf-\u25ff\u{1f44c}-\u{1f44e}⧫⬥⬧]/gu)||[]).length>3)add('wing',{},.2);if(/[\u2C00-\u2C5F]/.test(T))add('glag',{},.1);
  if(/^[><+\-.,[\]\s]+$/.test(T)&&n>20)add('bf',{},.1);if(/^(ook[.!?]\s*)+$/i.test(T))add('ook',{},.1);if(/^[iso\s]+$/.test(T)&&n>8||/^[idso\s]+$/.test(T)&&n>12)add('dead',{},.4);
  if(/^[ACGTU\s]+$/i.test(T)&&n>8&&n%3===0){add('codon',{},.6);add('dna4',{},1)}
  if(/^[IVXLCDM\s,.-]+$/i.test(T)&&T.split(/[\s,.-]+/).length>2)add('roman',{},.3);if(/\b(alpha|alfa|bravo|charlie|delta|foxtrot|golf|hotel|juliet|kilo|lima|november|oscar|papa|quebec|romeo|sierra|tango|uniform|victor|whiskey|yankee|zulu)\b/i.test(T)&&T.split(/\s+/).length>1)add('nato',{},.3);
  if(/^(\.+[\s,/]+)+\.+$/.test(T)||/^([|]+\s+)+[|]+$/.test(T)){const d=T.split(/[\s,/]+/).map(x=>x.length);if(Math.max(...d)<6)r.push(['=',d.join(''),.3,'Стук: считаем удары'])}
  if(T.split(/\s+/).length>2&&/^([A-Z][a-z]?\s*)+$/.test(T)&&/\s[A-Z][a-z]?\s/.test(T))add('elem',{},.8);if(/[\u{1D400}-\u{1D7FF}ⓐ-ⓩⒶ-Ⓩ🅐-🆉ａ-ｚＡ-Ｚᴀ-ᴢ]/u.test(T))add('fancy',{},.1);if(/[ɐǝɹʇɥʍʎɯ]/.test(T))add('flip',{},.1);
  if(/^(black|brown|red|orange|yellow|green|blue|violet|gr[ae]y|white|[\s,-])+$/i.test(T))add('resist',{},.3);
  // кусок кода внутри обычного текста
  if(/\s/.test(T)){for(const w of T.match(/[A-Za-z0-9+/]{14,}={0,2}/g)||[])if(w!==S&&/\d|[a-z][A-Z]/.test(w))r.push(['=',w,.7,'Отдельный кусок '+w.slice(0,12)+'…']);for(const w of T.match(/(?:[01]{8}\s?){2,}/g)||[])if(w.trim()!==T)r.push(['=',w.trim(),.5,'Отдельный кусок двоичного кода']);const h=T.match(/(?:\b[0-9a-f]{2}\s){4,}[0-9a-f]{2}\b/i);if(h&&h[0]!==T)r.push(['=',h[0],.5,'Отдельный кусок hex'])}
  return r};
const BYT={hex:1,b64:1,b32:1,b58:1,b62:1,b45:1,b85:1,b91:1,b92:1,b100:1,bignum:1,bin:1,dec:1,oct:1,uu:1,dna4:1,manch:1};
// Быстрые преобразования букв, после которых остаётся только проверить, речь ли это
const leaves=(t,o)=>{const r=[];const lc=(t.match(/[A-Za-z]/g)||[]).length,rc=(t.match(/[А-Яа-яЁё]/g)||[]).length,tot=t.replace(/\s/g,'').length;const n=Math.max(lc,rc);if(n<3||n/tot<.5)return r;const l=rc>lc?'ru':'en',L=X.lm(l);const put=(id,p,c,lab)=>{try{const x=X.run(id,t,p);if(x&&x!==t)r.push({t:x,id,p,c,l:lab})}catch{}};
  const cands=[];for(const[A,ak]of l==='ru'?[[RU,'ru'],[RU32,'ru32']]:[[EN,'en']]){const M=A.length,cv=toL(A,L),mp=cv(range(M)),full=X.idx(t,A),ix=full.slice(0,160),m=ix.length,b=new Uint8Array(m),bw=new Uint8Array(m);
    for(let a=1;a<M;a++){if(X.gcd(a,M)>1)continue;const ai=X.inv(a,M);for(let s=0;s<M;s++){for(let i=0;i<m;i++){const v=mp[mod(ai*(ix[i]-s),M)];b[i]=v;bw[m-1-i]=v}const triv=a===1&&s===0,sc=x=>m>3?Q(x,L)-(m-3)*L.rmean:x.reduce((q,y)=>q+L.ul[y],0)+m*1.3;const c=a===1?lg(M):a===M-1?lg(M)+.2:lg(M*X.range(M).filter(z=>X.gcd(z,M)<2).length);if(!triv)cands.push([sc(b)-c,a,s,ak,c,0,M]);if(a===1||a===M-1)cands.push([sc(bw)-c-.6,a,s,ak,triv?.6:c+.6,1,M])}}}
  cands.sort((x,y)=>y[0]-x[0]);const seen=new Set();for(const[,a,s,ak,c,rv,M]of cands.slice(0,l==='ru'?10:7)){let id,p,lab;if(a===1){id='caesar';p={n:s,abc:ak};lab=s?`Цезарь, сдвиг ${s}`+(M===26&&s===13?' (ROT13)':''):''}else if(a===M-1&&s===M-1){id='atbash';p={abc:ak};lab='Атбаш'}else{id='affine';p={a,b:s,abc:ak};lab=a===M-1?`Атбаш и сдвиг ${mod(s+1,M)}`:`Аффинный шифр, a=${a}, b=${s}`}
    try{let x=s||a>1?X.run(id,t,p):t;if(rv)x=X.rev(x);if(seen.has(x))continue;seen.add(x);r.push({t:x,id:s||a>1?id:'rev',p:s||a>1?p:{m:'all'},c,l:(lab||'')+(rv?(lab?', затем ':'')+'задом наперёд':''),rv})}catch{}}
  put('rev',{m:'words'},.9,'Каждое слово задом наперёд');put('layout',{},.7,'Раскладка клавиатуры');if(l==='en'){put('dvorak',{},1.3,'Раскладка Дворака');for(const k of[-1,1])put('kshift',{n:k},1.3,`Сдвиг по клавиатуре ${k>0?'влево':'вправо'}`);if(/\d|[@$!|]/.test(t))put('leet',{},.6,'Leet: цифры вместо букв');if(/ay\b/i.test(t))put('pig',{},.6,'Поросячья латынь')}
  if(l==='ru'){put('salt',{},.8,'Солёный язык');put('litorea',{},.8,'Простая литорея')}
  if(n<1200&&n>5){const s=t.replace(/\s+/g,'').length===t.length?t:X.only(t,l==='ru'?RU:EN);const L2=[];const q=(id,p,c,lab)=>{try{const x=X.run(id,t,{...p,kp:/\s/.test(t)?'nosp':'all'});L2.push([X.quad(X.lidx(x.slice(0,200),L),L),{t:x,id,p:{...p,kp:/\s/.test(t)?'nosp':'all'},c,l:lab}])}catch{}};for(let k=2;k<Math.min(12,n);k++){for(let off=0;off<Math.min(2*k-2,12);off++)q('rail',{k,off},off?2.1:1.1,`Изгородь, рельсов ${k}${off?', смещение '+off:''}`)}for(let w=2;w<=Math.min(40,n>>1);w++)q('scyt',{w},1.5,'Скитала, ширина '+w);q('swap',{},1,'Перестановка соседних букв');L2.sort((a,b)=>b[0]-a[0]);r.push(...L2.slice(0,4).map(x=>x[1]))}
  return r};
X.auto=(text,o={},tick=nop)=>{const t0=Date.now(),lim=o.ms||6000,out=[],seen=new Set(),Qn=[],notes=X.notes(text),bins=[],extra=[];let start=text.trim()===''?text:text.replace(/^\n+|\s+$/g,'');
  const key=t=>t.length+':'+t.slice(0,300);
  const see=(t,chain,sc,leaf)=>{const R=X.rate(t),nt=X.notes(t),nb=chain.length?nt.reduce((a,x)=>a+x[1],0):0;let e=R.l?R.ev:0;const other=(t.replace(/[\s\p{L}]/gu,'').length)/Math.max(1,t.replace(/\s/g,'').length);if(R.l&&other>.35)e=Math.min(e,1.5);const score=sc+e+nb;out.push({t,chain,score,ev:e,sc,l:R.l,notes:nt.map(x=>x[0])});return score};
  const push=(t,chain,sc)=>{const k=key(t);if(seen.has(k)||t.length>200000)return;seen.add(k);const s=chain.length?see(t,chain,sc):0;Qn.push({t,chain,sc,s})};
  push(start,[],0);const r0=X.rate(start),plain=r0.l&&r0.ev>8&&r0.g>.35;
  let cnt=0;while(Qn.length&&cnt<(o.nodes||500)&&Date.now()-t0<lim){let bi=0;for(let i=1;i<Qn.length;i++)if(Qn[i].sc-Qn[i].chain.length*.3>Qn[bi].sc-Qn[bi].chain.length*.3)bi=i;const N=Qn.splice(bi,1)[0];cnt++;if(cnt%5===0)tick('Перебор кодировок: '+cnt,Math.min(.95,(Date.now()-t0)/lim)*(o.deep?.3:1));
    if(N.chain.length>7)continue;const best=out.reduce((a,x)=>Math.max(a,x.score),0);if(best>25&&N.sc<best-25)continue;
    const nm=id=>X.by[id]?.n;
    for(let[id,p,c,l]of guard(N.t)){if(id==='!'){extra.push(l);continue}const ch=N.chain.slice();
      if(id==='='){push(p,[...ch,{id:null,l,p:{}}],N.sc-c);continue}
      if(id==='~b64'){try{const x=p.map(q=>X.outb(X.b64d(q),'utf-8')).join('\n');if(X.printable(x)>.97)push(x,[...ch,{id:null,l,p:{}}],N.sc-c+charEv(x))}catch{}continue}
      let src=N.t;if(id[0]==='>'){id=id.slice(1);src=p;p={};ch.push({id:null,l,p:{}});l=null}
      let x;try{x=X.run(id,src,p)}catch{continue}if(!x||x.length<1||x===src)continue;const st={id,p,l:l||nm(id)+pl(id,p)};
      if(BYT[id]){let u=x;if(X.printable(x)<.97||/\ufffd/.test(x)){let b=null;try{b=X.unhex(X.run(id,src,{...p,cs:'hex'}).replace(/\s/g,''))}catch{}if(b&&b.length>3){const m=X.magicOf(b);if(m){out.push({t:x,chain:[...ch,st],score:N.sc-c+9,ev:0,sc:N.sc-c+9,l:null,notes:[`Внутри файл: ${m.n}, ${b.length} байт`],file:{hex:X.hex(b.slice(0,3e6)),e:m.e}});if(b[0]===31||b[0]===120){}}
              if(b[0]===31&&b[1]===139||b[0]===120)try{const z=X.outb(X.inflate(b));if(X.printable(z)>.95)push(z,[...ch,st,{id:null,l:'Распаковка '+(b[0]===31?'gzip':'zlib'),p:{}}],N.sc-c+10)}catch{}if(!m&&N.sc-c>-2&&bins.length<12)bins.push({b,chain:[...ch,st],sc:N.sc-c})}continue}
        if(x.length>7&&x.length<5000&&(x.match(/[\p{L}\s]/gu)||[]).length/x.length<.62&&!/^[\d\s.,;:\-/|]+$|^[0-9a-f\s]+$/i.test(x)&&bins.length<12)try{bins.push({b:X.unhex(X.run(id,src,{...p,cs:'hex'}).replace(/\s/g,'')),chain:[...ch,st],sc:N.sc-c})}catch{}
        push(x,[...ch,st],N.sc-c+charEv(x)*(id==='bin'&&(p.bits==='5'||p.bits==='6')?.3:1))}
      else{if(X.printable(x)<.9)continue;const bad=(x.match(/[?�□]/g)||[]).length/x.length;push(x,[...ch,st],N.sc-c-bad*x.length*.8)}}
    if(!(N===undefined)&&(N.chain.length||!plain))for(const f of leaves(N.t,o)){const ch=[...N.chain,{id:f.id,p:f.p,l:f.l}];if(f.rv&&f.id!=='rev')ch.push({id:'rev',p:{m:'all'},l:null,hide:1});see(f.t,ch,N.sc-f.c,1)}
    if(N.t.length>12&&(N.chain.length||plain)){const R=X.rate(N.t);if(R.l&&R.ev>4)for(const[hl,h]of X.hidden(N.t).slice(0,40)){if(h.length<4||h.length>400)continue;const e=X.rate(h);if(e.l&&e.ev-2.4>1.5&&e.g>.3)extra.push(`${hl}: ${h.slice(0,160)}`)}}}
  // XOR одним байтом и ключами из подсказок
  for(const{b,chain,sc}of bins){const ks=(o.keys||'').split(/[\s,;]+/).filter(Boolean);for(const k of ks){const kb=X.s2b(k),x=X.outb(Array.from(b,(v,i)=>v^kb[i%kb.length]));if(X.printable(x)>.95)push(x,[...chain,{id:'xor',p:{key:k,kf:'txt'},l:`XOR, ключ «${k}»`}],sc-1+charEv(x))}
    if(b.length>=6)try{for(const r of X.crackXor(b,{max:o.deep?Math.min(32,b.length/6|0)||1:Math.max(1,Math.min(6,b.length/8|0))}).slice(0,2))if(r.s>2&&X.printable(r.t)>.9){see(r.t,[...chain,{id:'xor',p:r.p,l:r.l}],sc-r.c+2)}}catch{}}
  const cut=()=>{out.sort((a,b)=>b.score-a.score);const d=new Set(),r=[];for(const x of out){const k=x.t.toLowerCase().replace(/ё/g,'е').replace(/[^\p{L}\p{N}]/gu,'').slice(0,200)||x.t.slice(0,100);if(d.has(k))continue;d.add(k);r.push(x)}return r};
  // взлом букв
  if(o.deep){const B=cut();const top0=B[0]?.score||0;const nodes=[{t:start,chain:[],sc:0},...B.filter(x=>x.chain.length&&x.sc>-1&&x.ev<6).sort((a,b)=>b.sc-a.sc)].filter(x=>{const q=(x.t.match(/\p{L}/gu)||[]).length;return q>7&&q/x.t.replace(/\s/g,'').length>.6||/[\u16a0-\u16f0]{3}/.test(x.t)||/^[\d\s.,-]+$/.test(x.t)||/^[.\-/|\s]+$/.test(x.t)}).slice(0,3);
    if(!(top0>14)&&!plain)for(let i=0;i<nodes.length;i++){const N=nodes[i],a=.3+.7*i/nodes.length,w=.7/nodes.length;const jobs=X.jobs(N.t,o);for(let j=0;j<jobs.length;j++){const[nm2,f]=jobs[j];tick(nm2,a+w*j/jobs.length);let r=[];try{r=f((l,q)=>tick(l,a+w*(j+q)/jobs.length))}catch{continue}
          for(const x of r.slice(0,3))out.push({t:x.sp||x.t,chain:[...N.chain,{id:x.id,p:x.p,l:x.l}],score:N.sc+x.s,ev:x.ev,sc:N.sc-x.c,l:X.rate(x.t).l,notes:X.notes(x.t).map(q=>q[0])});if(r[0]&&r[0].s>12&&r[0].ev>20)break}if(cut()[0]?.score>12)break}}
  const res=cut().filter(x=>x.score>-3).slice(0,o.top||14);for(const x of res)if(x.l&&!/\s/.test(x.t.trim())&&x.t.length>7&&x.ev>2){const s=sp(x.t,x.l);if(s)x.sp=s}
  return{res,notes:notes.map(x=>x[0]),extra:X.uniq(extra).slice(0,12),plain:plain?r0.l:null,n:cnt,ms:Date.now()-t0}};
const pl=(id,p)=>{const e=X.by[id],r=[];for(const q of e.p)if(p[q.k]!==undefined&&p[q.k]!==q.v&&q.k!=='cs')r.push(q.t==='sel'?String((q.o.find(z=>z[0]===p[q.k])||[0,p[q.k]])[1]):q.t==='bool'?(p[q.k]?q.n.toLowerCase():''):q.n.toLowerCase()+' '+p[q.k]);const s=r.filter(Boolean).join(', ');return s?' ('+s+')':''};
X.plabel=pl;
// Очередь взломщиков для текста, самые вероятные вперёд
X.jobs=(t,o={})=>{const J=[],T=t.trim();if((T.match(/[\u16a0-\u16f0]/g)||[]).length>2)return[['Руны',k=>X.crackGem(T,o,k)]];
  if(/^[.\-/|\s·•—–_]+$/.test(T)||/^[\d\s]+$/.test(T)){const nn=T.split(/\s+/);if(nn.length<3||/^[.\-]+$/.test(T))J.push(['Запись без разделителей',k=>X.crackGlue(T,o,k)]);if(nn.length>30)J.push(['Числа вместо букв',k=>X.crackMono(T,{...o,unit:'tok'},k)]);const s=T.replace(/\s/g,'');if(/^\d+$/.test(s)&&nn.length<30&&s.length>60&&s.length%2===0)J.push(['Пары цифр вместо букв',k=>X.crackMono(s,{...o,unit:'2'},k)]);return J}
  const l=lang(t),A=l==='ru'?RU:EN,ix=X.idx(t,A),n=ix.length,L=X.lm(l),ic=X.ioc(ix),hi=l==='ru'?.053:.0655,lo=1/A.length;const flat=(ic-lo)/(hi-lo);const v=toL(A,L)(ix);let uni=0;for(const x of v)uni+=L.ul[x];uni/=n;let mu=0;for(const p of L.u)if(p)mu+=p*lg(p);const like=uni>mu-.09;
  const dict=['Словарные ключи',k=>X.crackDict(t,{...o,n:n<30?12000:undefined},k)],mono=['Простая замена',k=>X.crackMono(t,o,k)],vig=['Виженер и родственники',k=>X.crackVig(t,{...o,type:'all'},k)],rt=['Маршрутные перестановки',k=>X.crackRoutes(t,o,k)],col=['Перестановка столбцов',k=>X.crackColumn(t,{...o,fast:n>200},k)];
  if(flat>.6&&like)J.push(rt,col,dict,mono);else if(flat>.6)J.push(...(n>=25?[mono]:[]),dict,rt);else J.push(...(n>=20?[vig]:[]),dict,...(n>=25?[mono]:[]));
  if(l==='en'&&n>70&&n%2===0&&flat<.75&&flat>-.1)J.push(['Плейфер',k=>X.crackSquare(t,{...o,type:'playfair'},k)]);if(n>40)J.push(['Хилл',k=>X.crackHill(t,o,k)]);if(l==='en'&&n>=90&&flat<.4)J.push(['Энигма',k=>X.crackEnigma(t,o,k)]);return J};
};(globalThis.__ENG=globalThis.__ENG||[]).push(F);F(globalThis.X=globalThis.X||{});})();
