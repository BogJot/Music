// Ядро: алфавиты, байты, хеши, статистика и языковая модель. Работает в окне, в воркере и в node.
(function(){
const F=function(X){
'use strict';
const EN=X.EN='ABCDEFGHIJKLMNOPQRSTUVWXYZ';
const RU=X.RU='АБВГДЕЁЖЗИЙКЛМНОПРСТУФХЦЧШЩЪЫЬЭЮЯ';
const RU32=X.RU32=RU.replace('Ё','');
const mod=X.mod=(a,n)=>((a%n)+n)%n;
const gcd=X.gcd=(a,b)=>{while(b)[a,b]=[b,a%b];return Math.abs(a)};
X.inv=(a,n)=>{a=mod(a,n);for(let i=1;i<n;i++)if(a*i%n===1)return i;return 0};
X.range=n=>Array.from({length:n},(_,i)=>i);
X.rev=s=>[...s].reverse().join('');
X.chunk=(s,n)=>{const r=[];for(let i=0;i<s.length;i+=n)r.push(s.slice(i,i+n));return r};
X.uniq=s=>[...new Set(s)].join('');
X.hasRu=s=>/[а-яё]/i.test(s);
X.hasEn=s=>/[a-z]/i.test(s);
X.isUp=c=>c!==c.toLowerCase();
// Алфавит по параметру или по тексту
X.abc=(sel,t,custom)=>{
  if(sel==='en')return EN; if(sel==='ru')return RU; if(sel==='ru32')return RU32;
  if(sel==='custom'&&custom)return X.uniq(custom.toUpperCase());
  const r=(t.match(/[а-яё]/gi)||[]).length,e=(t.match(/[a-z]/gi)||[]).length;
  return r>e?RU:EN;
};
// Подготовка: Ё→Е для 32-буквенного алфавита
X.fix=(t,A)=>A===RU32?t.replace(/ё/g,'е').replace(/Ё/g,'Е'):t;
// Побуквенная замена с сохранением регистра и посторонних знаков: f(индекс, номер буквы)
X.mapL=(t,A,f)=>{
  let k=0,o='';
  for(const c of X.fix(t,A)){
    const u=c.toUpperCase(),i=A.indexOf(u);
    if(i<0||u.length>1){o+=c;continue}
    const r=f(i,k++,u); const ch=typeof r==='number'?A[mod(r,A.length)]:r;
    o+=c===u?ch:ch.toLowerCase();
  }
  return o;
};
X.only=(t,A)=>[...X.fix(t,A).toUpperCase()].filter(c=>A.includes(c)).join('');
X.idx=(t,A)=>[...X.only(t,A)].map(c=>A.indexOf(c));
X.keyed=(key,A)=>X.uniq(X.only(key||'',A)+A);
// Разложить буквы обратно по местам исходного текста (пробелы и знаки остаются)
X.relay=(t,A,s)=>{let i=0,o='';for(const c of X.fix(t,A)){const u=c.toUpperCase();if(A.includes(u)&&u.length===1){const r=s[i++]??'';o+=c===u?r:r.toLowerCase()}else o+=c}return o+s.slice(i)};
X.nums=t=>(t.match(/(?<![\p{L}\d])-?\d+|\d+/gu)||[]).map(Number);

// ---- байты ----
X.bytes2lat=b=>{let s='';for(let i=0;i<b.length;i+=8192)s+=String.fromCharCode.apply(null,b.subarray?b.subarray(i,i+8192):b.slice(i,i+8192));return s};
X.utf8=b=>{try{return new TextDecoder('utf-8',{fatal:true}).decode(b instanceof Uint8Array?b:Uint8Array.from(b))}catch{return null}};
X.b2s=b=>{b=b instanceof Uint8Array?b:Uint8Array.from(b);const u=X.utf8(b);return u!==null?u:X.bytes2lat(b)};
X.s2b=s=>{let hi=false;for(let i=0;i<s.length;i++){const c=s.charCodeAt(i);if(c>255)return new TextEncoder().encode(s);if(c>127)hi=true}
  if(!hi)return Uint8Array.from(s,c=>c.charCodeAt(0));return Uint8Array.from(s,c=>c.charCodeAt(0))};
X.u8=s=>new TextEncoder().encode(s);
X.hex=b=>Array.from(b,x=>x.toString(16).padStart(2,'0')).join('');
X.unhex=s=>{s=s.replace(/0x|\\x|[^0-9a-f]/gi,'');const r=[];for(let i=0;i+1<s.length;i+=2)r.push(parseInt(s.substr(i,2),16));return Uint8Array.from(r)};

// ---- хеши (нужны и в воркере, и для стеганографии) ----
X.md5=b=>{
  b=typeof b==='string'?X.u8(b):b;
  const K=X._k5||(X._k5=X.range(64).map(i=>Math.floor(Math.abs(Math.sin(i+1))*2**32)|0));
  const S=[7,12,17,22,5,9,14,20,4,11,16,23,6,10,15,21];
  const n=b.length,N=((n+8>>6)+1)*64,m=new Uint8Array(N);m.set(b);m[n]=128;const dv=new DataView(m.buffer);
  dv.setUint32(N-8,n*8>>>0,true);dv.setUint32(N-4,Math.floor(n/2**29),true);
  let a0=0x67452301,b0=0xefcdab89|0,c0=0x98badcfe|0,d0=0x10325476;
  for(let o=0;o<N;o+=64){let A=a0,B=b0,C=c0,D=d0;
    for(let i=0;i<64;i++){let f,g;const q=i>>4;
      if(q===0){f=(B&C)|(~B&D);g=i}else if(q===1){f=(D&B)|(~D&C);g=(5*i+1)&15}else if(q===2){f=B^C^D;g=(3*i+5)&15}else{f=C^(B|~D);g=(7*i)&15}
      f=(f+A+K[i]+dv.getInt32(o+g*4,true))|0;A=D;D=C;C=B;const s=S[q*4+(i&3)];B=(B+((f<<s)|(f>>>(32-s))))|0}
    a0=(a0+A)|0;b0=(b0+B)|0;c0=(c0+C)|0;d0=(d0+D)|0}
  const r=new Uint8Array(16),w=new DataView(r.buffer);[a0,b0,c0,d0].forEach((v,i)=>w.setInt32(i*4,v,true));return r;
};
X.crc32=b=>{let T=X._crc;if(!T){T=X._crc=new Uint32Array(256);for(let i=0;i<256;i++){let c=i;for(let k=0;k<8;k++)c=c&1?0xEDB88320^(c>>>1):c>>>1;T[i]=c}}let c=-1;for(let i=0;i<b.length;i++)c=T[(c^b[i])&255]^(c>>>8);return(c^-1)>>>0};

// ---- статистика ----
X.freq=(t,A)=>{const m=new Map();for(const c of X.only(t,A))m.set(c,(m.get(c)||0)+1);return m};
X.ioc=a=>{const m=new Map();for(const x of a)m.set(x,(m.get(x)||0)+1);let s=0;for(const v of m.values())s+=v*(v-1);const n=a.length;return n>1?s/(n*(n-1)):0};
X.entropy=a=>{const m=new Map();for(const x of a)m.set(x,(m.get(x)||0)+1);let e=0;const n=a.length;for(const v of m.values())e-=v/n*Math.log2(v/n);return e};
X.kasiski=(s,max=30)=>{const pos=new Map(),f=new Map();for(let L=3;L<=5;L++)for(let i=0;i+L<=s.length;i++){const k=s.slice(i,i+L);if(pos.has(k)){const d=i-pos.get(k);for(let j=2;j<=max;j++)if(d%j===0)f.set(j,(f.get(j)||0)+1)}pos.set(k,i)}return[...f].sort((a,b)=>b[1]-a[1])};
X.periodIC=(ix,max=30)=>{const r=[];for(let p=1;p<=Math.min(max,ix.length>>1);p++){let s=0;for(let c=0;c<p;c++)s+=X.ioc(ix.filter((_,i)=>i%p===c));r.push([p,s/p])}return r};

// ---- языковая модель ----
const RUK='abcdefghijklmnopqrstuvwxyz234567';
const LM=X.LM={};
X.lm=l=>{
  if(LM[l])return LM[l];
  const A=l==='ru'?RU32:l==='gem'?X.GEM.r.join?.('')??X.GEM.r:EN,n=A.length,low=A.toLowerCase();
  const words=[],lp=new Map();let tot=0;
  for(const line of X[l==='ru'?'Wru':'Wen'].split('\n')){const k=line.indexOf(':'),z=-(+line.slice(0,k)+.5)/10;
    for(let w of line.slice(k+1).split(' ')){if(l==='ru'){let s='';for(const c of w)s+=low[RUK.indexOf(c)];w=s}else if(l==='gem'){w=X.g2i(w).map(i=>A[i]??'').join('');if(!w||lp.has(w))continue}words.push(w);lp.set(w,z);tot+=10**z}}
  // слова загадок, которых нет в частотном словаре
  if(l!=='gem')for(const w of(l==='ru'?'ребус ребусы морзе широта долгота шифровка':'sos cypher pgp rsa tor riddles spectrogram stego outguess').split(' '))if(!lp.has(w)){const z=w==='sos'?-3.6:-4.8;words.push(w);lp.set(w,z);tot+=10**z}
  // частоты букв и n-грамм считаем по синтетическому тексту из слов: точно внутри слова, выборкой на стыках
  const N4=n**4,q=new Float32Array(N4),uni=new Float64Array(n),bi=new Float64Array(n*n),first=new Float64Array(n);
  const ix=words.map(w=>Uint8Array.from(w,c=>low.indexOf(c)));
  const cum=new Float64Array(words.length);let s=0;
  words.forEach((w,i)=>{s+=10**lp.get(w)/tot;cum[i]=s});
  let seed=12345;const rnd=()=>{seed=(Math.imul(seed,1103515245)+12345)&0x7fffffff;return seed/0x7fffffff};
  let h=0,p=0;const M=600000,n3=n*n*n;
  for(let k=0;k<M;k++){const r=rnd();let a=0,b=words.length-1;while(a<b){const m=(a+b)>>1;if(cum[m]<r)a=m+1;else b=m}
    const w=ix[a];first[w[0]]++;for(let i=0;i<w.length;i++){const c=w[i];uni[c]++;bi[p*n+c]++;p=c;h=(h%n3)*n+c;q[h]++}}
  // редкие слова добавляем с их ожидаемым весом, чтобы словарь целиком попал в модель
  ix.forEach((w,i)=>{const f=10**lp.get(words[i])/tot*M;if(f<3){let v=0;for(let k=0;k<w.length;k++){v=(v%n3)*n+w[k];if(k>2)q[v]+=.5}}});
  let T=0;for(let i=0;i<N4;i++)T+=q[i];
  const fl=Math.log10(.02/T);for(let i=0;i<N4;i++)q[i]=q[i]>0?Math.log10(q[i]/T):fl;
  const U=uni.reduce((a,b)=>a+b);const u=Array.from(uni,x=>(x+1)/(U+n)),ul=u.map(Math.log10);
  const bl=new Float32Array(n*n);for(let i=0;i<n;i++){let S=0;for(let j=0;j<n;j++)S+=bi[i*n+j]+.5;for(let j=0;j<n;j++)bl[i*n+j]=Math.log10((bi[i*n+j]+.5)/S)}
  let mean=0;{let a=0,c=0;for(let i=0;i<N4;i++)if(q[i]>fl){const pr=10**q[i];a+=pr*q[i];c+=pr}mean=a/c}
  let rmean=0;for(let i=0;i<N4;i+=7)rmean+=q[i];rmean/=Math.ceil(N4/7);
  return LM[l]={l,A,low,n,q,u,ul,bl,lp,words,mean,rmean,fl,bg:-Math.log10(n),maxw:16};
};
X.quad=(ix,L)=>{const n=L.n,n3=n*n*n,q=L.q;if(ix.length<4)return L.rmean*1;let h=ix[0]*n*n+ix[1]*n+ix[2],s=0;for(let i=3;i<ix.length;i++){h=(h%n3)*n+ix[i];s+=q[h]}return s/(ix.length-3)};
X.lidx=(t,L)=>{const o=[];if(L.l==='gem')return X.g2i(t).filter(x=>typeof x==='number');const s=(L.l==='ru'?t.toLowerCase().replace(/ё/g,'е'):t.toLowerCase());for(let i=0;i<s.length;i++){const k=L.low.indexOf(s[i]);if(k>=0)o.push(k)}return o};
// Разбиение на слова. ev — десятичный логарифм правдоподобия против случайных букв: чем больше, тем увереннее это речь.
X.segment=(s,L)=>{
  const n=s.length,best=new Float64Array(n+1).fill(-1e9),back=new Int32Array(n+1),unk=new Uint8Array(n+1);best[0]=0;
  const pen=-.55;
  for(let i=0;i<n;i++){if(best[i]<-1e8)continue;
    const c=L.low.indexOf(s[i]);
    const b=best[i]+(c<0?-1:L.ul[c])*1+pen-(unk[i]?0:1.2);if(b>best[i+1]){best[i+1]=b;back[i+1]=i;unk[i+1]=1}
    for(let k=1;k<=L.maxw&&i+k<=n;k++){const p=L.lp.get(s.substr(i,k));if(p!==undefined){const v=best[i]+p;if(v>best[i+k]){best[i+k]=v;back[i+k]=i;unk[i+k]=0}}}}
  const w=[];let i=n;while(i>0){let j=back[i];if(unk[i]){while(j>0&&unk[j])j=back[j];w.push([s.slice(j,i),0])}else w.push([s.slice(j,i),1]);i=j}
  w.reverse();
  return{words:w,ev:best[n]-n*L.bg,n};
};
X.spaced=(t,l)=>{const L=X.lm(l);const s=(l==='ru'?t.toLowerCase().replace(/ё/g,'е'):t.toLowerCase()).replace(/[^a-zа-я]/g,'');return X.segment(s.slice(0,20000),L).words.map(w=>w[0]).join(' ')};
// Оценка произвольного текста: на каком он языке и насколько похож на речь
X.rate=t=>{
  let r=0,e=0;for(let i=0;i<t.length;i++){const c=t.charCodeAt(i);if(c>1039&&c<1104||c===1105||c===1025)r++;else if(c>64&&c<91||c>96&&c<123)e++}
  if(!r&&!e)return{l:null,ev:-1,g:0,n:0};
  const l=r>=e?'ru':'en',L=X.lm(l);
  const low=(l==='ru'?t.toLowerCase().replace(/ё/g,'е'):t.toLowerCase());
  const s=(l==='ru'?low.replace(/[^а-я]/g,''):low.replace(/[^a-z]/g,'')).slice(0,1500);
  const n=s.length;let sg=X.segment(s,L),ev=sg.ev;
  // если пробелы есть и они стоят на местах слов, это сильный довод
  const tk=(low.slice(0,2000).match(l==='ru'?/[а-я]+/g:/[a-z]+/g)||[]);
  if(tk.length>1){let q=0;for(const w of tk){const p=L.lp.get(w);q+=p!==undefined?p-w.length*L.bg:-.5-w.length*.35}ev=Math.max(ev,q+Math.min(tk.length*.25,4))}
  // повторяющийся узор не считается речью: каждая четвёрка букв учитывается один раз
  if(n>15){const m=Math.min(n,320),u=new Set();for(let i=0;i+4<=m;i++)u.add(s.substr(i,4));const d=u.size/(m-3);if(d<.75&&ev>0)ev*=d*d/.5625}
  return{l,ev,g:ev/Math.max(1,n),n};
};
// Распаковка deflate (raw), zlib и gzip без браузерных API
X.inflate=(b,raw)=>{let p=0;if(!raw){if(b[0]===31&&b[1]===139){const f=b[3];p=10;if(f&4)p+=2+b[p]+(b[p+1]<<8);if(f&8){while(b[p++]);}if(f&16){while(b[p++]);}if(f&2)p+=2}else if((b[0]&15)===8&&((b[0]<<8)+b[1])%31===0)p=2;else throw Error('Это не zlib и не gzip')}
  let bb=0,bn=0,o=new Uint8Array(Math.max(1024,b.length*4)),n=0;const bits=k=>{while(bn<k){if(p>=b.length)throw Error('Сжатые данные обрываются');bb|=b[p++]<<bn;bn+=8}const v=bb&((1<<k)-1);bb>>>=k;bn-=k;return v};
  const put=c=>{if(n===o.length){if(n>3e8)throw Error('Слишком большой результат');const q=new Uint8Array(n*2);q.set(o);o=q}o[n++]=c};
  const tree=L=>{const c=new Uint16Array(16),f=new Uint16Array(16),s=new Uint16Array(L.length);for(const l of L)c[l]++;c[0]=0;for(let i=1;i<16;i++)f[i]=f[i-1]+c[i-1];L.forEach((l,i)=>{if(l)s[f[l]++]=i});return{c,s}};
  const sym=t=>{let c=0,f=0,i=0;for(let l=1;l<16;l++){c|=bits(1);const k=t.c[l];if(c-k<f)return t.s[i+c-f];i+=k;f=(f+k)<<1;c<<=1}throw Error('Повреждённые сжатые данные')};
  const LB=[3,4,5,6,7,8,9,10,11,13,15,17,19,23,27,31,35,43,51,59,67,83,99,115,131,163,195,227,258],LX=[0,0,0,0,0,0,0,0,1,1,1,1,2,2,2,2,3,3,3,3,4,4,4,4,5,5,5,5,0],DB=[1,2,3,4,5,7,9,13,17,25,33,49,65,97,129,193,257,385,513,769,1025,1537,2049,3073,4097,6145,8193,12289,16385,24577],DX=[0,0,0,0,1,1,2,2,3,3,4,4,5,5,6,6,7,7,8,8,9,9,10,10,11,11,12,12,13,13];
  let last;do{last=bits(1);const ty=bits(2);if(ty===0){bb=bn=0;const l=b[p]|b[p+1]<<8;if((l^0xffff)!==(b[p+2]|b[p+3]<<8))throw Error('Повреждённые сжатые данные');p+=4;if(p+l>b.length)throw Error('Сжатые данные обрываются');for(let i=0;i<l;i++)put(b[p++])}
    else if(ty===3)throw Error('Повреждённые сжатые данные');else{let lt,dt;if(ty===1){const a=[];for(let i=0;i<288;i++)a.push(i<144?8:i<256?9:i<280?7:8);lt=tree(a);dt=tree(Array(30).fill(5))}else{const hl=bits(5)+257,hd=bits(5)+1,hc=bits(4)+4,O=[16,17,18,0,8,7,9,6,10,5,11,4,12,3,13,2,14,1,15],c=Array(19).fill(0);for(let i=0;i<hc;i++)c[O[i]]=bits(3);const ct=tree(c),a=[];while(a.length<hl+hd){const s=sym(ct);if(s<16)a.push(s);else{let v=0,r;if(s===16){v=a[a.length-1];r=3+bits(2)}else r=s===17?3+bits(3):11+bits(7);while(r--)a.push(v)}}lt=tree(a.slice(0,hl));dt=tree(a.slice(hl))}
      for(;;){const s=sym(lt);if(s<256)put(s);else if(s===256)break;else{const l=LB[s-257]+bits(LX[s-257]),ds=sym(dt),d=DB[ds]+bits(DX[ds]);if(d>n)throw Error('Повреждённые сжатые данные');for(let i=0;i<l;i++)put(o[n-d])}}}}while(!last);
  X.inflate.end=p;return o.slice(0,n)};
// Известные форматы файлов по первым байтам
const MG=[['89504e47','PNG','png'],['ffd8ff','JPEG','jpg'],['47494638','GIF','gif'],['25504446','PDF','pdf'],['504b0304','ZIP (или docx, apk, jar)','zip'],['504b0506','пустой ZIP','zip'],['1f8b08','gzip','gz'],['425a68','bzip2','bz2'],['377abcaf271c','7-Zip','7z'],['526172211a07','RAR','rar'],['fd377a585a00','XZ','xz'],['52494646','RIFF (WAV, WebP, AVI)','wav'],['4f676753','OGG','ogg'],['494433','MP3 с тегами','mp3'],['fffb','MP3','mp3'],['664c6143','FLAC','flac'],['4d546864','MIDI','mid'],['7f454c46','программа Linux (ELF)','elf'],['4d5a','программа Windows (EXE)','exe'],['49492a00','TIFF','tif'],['4d4d002a','TIFF','tif'],['53616c7465645f5f','данные, зашифрованные OpenSSL («Salted__»)','bin'],['53514c69746520','база SQLite','db'],['cafebabe','класс Java','class'],['3c3f786d6c','XML','xml'],['424d','BMP','bmp'],['00000100','иконка ICO','ico'],['1a45dfa3','WebM или MKV','mkv'],['85020c03','PGP, зашифрованное сообщение','gpg']];
X.magicOf=b=>{const h=X.hex(b.slice(0,16));for(const[m,n,e]of MG)if(h.startsWith(m)){if(e==='bmp'&&(b.length<26||(b[2]|b[3]<<8|b[4]<<16)>b.length+16))continue;if(m.length<=4&&e!=='bmp'&&b.length<64)continue;return{n,e}}if(h.slice(8,16)==='66747970')return{n:'MP4 или HEIC',e:'mp4'};if(b.length>262&&X.b2s(b.slice(257,262))==='ustar')return{n:'TAR',e:'tar'};return null};
// Доля печатных символов
X.printable=s=>{if(!s.length)return 0;let g=0,n=0;for(const ch of s){const c=ch.codePointAt(0);n++;if(c===10||c===13||c===9||c>31&&c<127||c>0x3ff&&c<0x460||c>0x1fff&&c<0x2070||c>0x20ff&&c<0x3000||c>0x169f&&c<0x16ff||c>=0x1f000&&c<0x1fbff||c===0xab||c===0xbb||c===0xa0||c===0xb0)g++}return g/n};
};
(globalThis.__ENG=globalThis.__ENG||[]).push(F);F(globalThis.X=globalThis.X||{});
})();
