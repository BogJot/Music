// Кодировки, азбуки и текстовые трюки. Каждая запись: {id,n,cat,d,h,p,enc,dec}
(function(){
const F=function(X){
'use strict';
const {EN,RU,RU32,mod}=X;
X.reg=X.reg||[];X.by=X.by||{};
const C=X.C=o=>{o.p=o.p||[];X.reg.push(o);X.by[o.id]=o};
const P=X.P={
  abc:{k:'abc',n:'Алфавит',t:'sel',v:'auto',o:[['auto','Авто'],['en','Латиница, 26'],['ru','Кириллица, 33'],['ru32','Кириллица без Ё, 32'],['custom','Свой']]},
  abcx:{k:'abcx',n:'Свой алфавит',t:'text',v:'',ph:'Например, АБВГ… или 0123…',if:p=>p.abc==='custom'},
  cs:{k:'cs',n:'Кодировка текста',t:'sel',v:'auto',o:[['auto','Авто'],['utf-8','UTF-8'],['windows-1251','Windows-1251'],['koi8-r','KOI8-R'],['ibm866','CP866 (DOS)'],['latin1','Latin-1'],['utf-16le','UTF-16 LE'],['utf-16be','UTF-16 BE'],['ebcdic','EBCDIC'],['hex','Показать как hex']]},
  key:(v,n='Ключ')=>({k:'key',n,t:'text',v}),
  num:(k,n,v,min,max)=>({k,n,t:'num',v,min,max}),
  sel:(k,n,v,o)=>({k,n,t:'sel',v,o}),
  bool:(k,n,v)=>({k,n,t:'bool',v}),
  area:(k,n,v,ph)=>({k,n,t:'area',v,ph}),
};
X.al=(p,t)=>X.abc(p.abc||'auto',t,p.abcx);
const EB={64:' ',75:'.',76:'<',77:'(',78:'+',79:'|',80:'&',90:'!',91:'$',92:'*',93:')',94:';',96:'-',97:'/',107:',',108:'%',109:'_',110:'>',111:'?',121:'`',122:':',123:'#',124:'@',125:"'",126:'=',127:'"',161:'~',192:'{',208:'}',224:'\\',21:'\n',37:'\n'};
[['abcdefghi',129],['jklmnopqr',145],['stuvwxyz',162],['ABCDEFGHI',193],['JKLMNOPQR',209],['STUVWXYZ',226],['0123456789',240]].forEach(([s,b])=>[...s].forEach((c,i)=>EB[b+i]=c));
// Байты в текст с учётом кодировки
X.outb=(b,cs='auto')=>{
  b=b instanceof Uint8Array?b:Uint8Array.from(b);
  if(cs==='hex')return X.hex(b).replace(/..(?=.)/g,'$& ');
  if(cs==='latin1')return X.bytes2lat(b);
  if(cs==='ebcdic')return Array.from(b,x=>EB[x]||'�').join('');
  if(cs!=='auto')return new TextDecoder(cs).decode(b);
  const u=X.utf8(b);if(u!==null)return u;
  let best=null;
  if(b.length<20000)for(const e of['windows-1251','koi8-r','ibm866']){const s=new TextDecoder(e).decode(b),r=X.rate(s);if(r.l==='ru'&&r.n>3&&r.n/s.length>.5&&r.ev>1.5&&r.g>.15&&(!best||r.ev>best[0]))best=[r.ev,s]}
  return best?best[1]:X.bytes2lat(b);
};
const encb=(t,cs)=>{
  if(!cs||cs==='auto'||cs==='utf-8'||cs==='hex')return X.u8(t);
  if(cs==='ebcdic')return Uint8Array.from([...t],c=>+(Object.keys(EB).find(k=>EB[k]===c)||111));
  if(cs==='utf-16le'||cs==='utf-16be'){const r=[];for(let i=0;i<t.length;i++){const c=t.charCodeAt(i);cs==='utf-16le'?r.push(c&255,c>>8):r.push(c>>8,c&255)}return Uint8Array.from(r)}
  if(cs==='latin1')return Uint8Array.from(t,c=>c.charCodeAt(0));
  const d=new TextDecoder(cs),m=new Map();for(let i=0;i<256;i++)m.set(d.decode(Uint8Array.of(i)),i);
  return Uint8Array.from([...t],c=>m.has(c)?m.get(c):63);
};
X.encb=encb;

// ---------- Морзе ----------
const ME='A.- B-... C-.-. D-.. E. F..-. G--. H.... I.. J.--- K-.- L.-.. M-- N-. O--- P.--. Q--.- R.-. S... T- U..- V...- W.-- X-..- Y-.-- Z--..';
const MR='А.- Б-... В.-- Г--. Д-.. Е. Ж...- З--.. И.. Й.--- К-.- Л.-.. М-- Н-. О--- П.--. Р.-. С... Т- У..- Ф..-. Х.... Ц-.-. Ч---. Ш---- Щ--.- Ъ--.-- Ы-.-- Ь-..- Э..-.. Ю..-- Я.-.-';
const MD='1.---- 2..--- 3...-- 4....- 5..... 6-.... 7--... 8---.. 9----. 0-----';
const MP={'.':'.-.-.-',',':'--..--','?':'..--..',"'":'.----.','!':'-.-.--','/':'-..-.','(':'-.--.',')':'-.--.-','&':'.-...',':':'---...',';':'-.-.-.','=':'-...-','+':'.-.-.','-':'-....-','_':'..--.-','"':'.-..-.','$':'...-..-','@':'.--.-.'};
const mk=s=>s.split(' ').map(x=>[x[0],x.slice(1)]);
const M=X.MORSE={en:new Map([...mk(ME),...mk(MD),...Object.entries(MP)]),ru:new Map([...mk(MR),['Ё','.'],...mk(MD),...Object.entries(MP),['.','......'],[',','.-.-.-'],['!','--..--']])};
const MI={};for(const l of['en','ru']){MI[l]=new Map();for(const[c,m]of M[l])if(!MI[l].has(m))MI[l].set(m,c)}
MI.ru.set('.--.-','Ъ');X.MI=MI;
X.morseTok=t=>{ // возвращает варианты: массив слов, слово = массив кодов
  t=t.trim().replace(/[•·∙●⋅*˙⚫⬤]/g,'.').replace(/[–—−_‒▬➖‐‑]/g,'-').replace(/…/g,'...').replace(/\r/g,'');
  const split=(s,w,l)=>s.split(w).map(x=>x.split(l).filter(Boolean)).filter(x=>x.length);
  const std=s=>{
    if(/[/|\\]/.test(s)){
      if(/[.\-] +[.\-]/.test(s))return split(s,/\s*[/|\\]+\s*/,/\s+/);
      return split(s,/[/|\\]{2,}|\s*\n\s*/,/[/|\\\s]/);
    }
    return split(s,/ {2,}|\t+|\n+/,/ +/);
  };
  if(/^[.\-\s/|\\]+$/.test(t))return[std(t),std(t.replace(/[.\-]/g,c=>c==='.'?'-':'.'))];
  const sy=[...new Set([...t.replace(/\s/g,'')])],r=[];
  const tr=(a,b,s)=>{const m=new Map([[a,'.'],[b,'-']]);if(s)m.set(s,/\s/.test(t)&&!s.w?'/':' ');return[...t].map(c=>m.get(c)||(/\s/.test(c)?c:'?')).join('')};
  if(sy.length===2){r.push(std(tr(sy[0],sy[1])),std(tr(sy[1],sy[0])))}
  else if(sy.length===3)for(const s of sy){const[a,b]=sy.filter(x=>x!==s);r.push(std(tr(a,b,s)),std(tr(b,a,s)))}
  return r;
};
X.morseDec=(v,l)=>v.map(w=>w.map(c=>MI[l].get(c)??'�').join('')).join(' ');
C({id:'morse',n:'Азбука Морзе',cat:'sign',d:'Точки и тире. Сам определяет, какими знаками записаны точка, тире и разделители, и язык.',h:'Два повторяющихся знака, короткие группы от 1 до 5 символов.',ex:'... --- ...',
  p:[P.sel('lang','Язык','auto',[['auto','Авто'],['en','Английский'],['ru','Русский']]),P.bool('swap','Поменять точку и тире местами',false)],
  enc:(t,p)=>{const l=p.lang==='auto'?(X.hasRu(t)?'ru':'en'):p.lang;return t.toUpperCase().trim().split(/\s+/).map(w=>[...w].map(c=>M[l].get(c)||'').filter(Boolean).join(' ')).join(' / ')},
  dec:(t,p)=>{const v=X.morseTok(t);if(!v.length)throw Error('Не вижу двух повторяющихся знаков, похожих на точку и тире');
    let best=null;v.forEach((x,i)=>{if(p.swap!==(i%2===1)&&(p.swap||/^[.\-•·∙●⋅*–—−_\s/|\\]+$/.test(t)))return;for(const l of p.lang==='auto'?['en','ru']:[p.lang]){const s=X.morseDec(x,l);const bad=(s.match(/�/g)||[]).length;const sc=X.rate(s).ev-bad*4-(l==='ru'?1.2:0);if(!best||sc>best[0])best=[sc,s]}});
    return best[1]}});
C({id:'morsebits',n:'Морзе сигналом (1 и 0)',cat:'sign',d:'Сигнал включён или выключен: точка 1, тире 111, между знаками 0, между буквами 000, между словами 0000000.',h:'Двоичная строка, где единицы идут по одной или по три.',
  p:[P.sel('lang','Язык','auto',[['auto','Авто'],['en','Английский'],['ru','Русский']])],
  enc:(t,p)=>X.by.morse.enc(t,p).split(' / ').map(w=>w.split(' ').map(c=>[...c].map(x=>x==='.'?'1':'111').join('0')).join('000')).join('0000000'),
  dec:(t,p)=>{let s=t.replace(/[^01]/g,'').replace(/^0+|0+$/g,'');let u=Math.min(...(s.match(/1+|0+/g)||['1']).map(x=>x.length));const m=s.split(new RegExp(`0{${u*5},}`)).map(w=>w.split(new RegExp(`0{${u*2},}`)).map(c=>c.split(/0+/).map(x=>x.length>=u*2?'-':'.').join('')).join(' ')).join(' / ');return X.by.morse.dec(m,{lang:p.lang||'auto',swap:false})}});

// ---------- числа -> символы ----------
const tok=(t,rx)=>t.match(rx)||[];
const base=(id,n,b,w,rx,d,h)=>C({id,n,cat:'code',d,h,p:[...(id==='bin'?[P.sel('bits','Бит на символ','auto',[['auto','Авто'],['8','8'],['7','7'],['5','5 (А=1)'],['6','6'],['16','16']]),P.bool('inv','Инвертировать 0 и 1',false),P.bool('rev','Биты задом наперёд',false)]:[]),P.cs],
  enc:(t,p)=>{let a=Array.from(encb(t,p.cs),x=>x.toString(b).padStart(w,'0'));if(id==='bin'){const L=+p.bits||8;if(L===16)a=[...Array(t.length)].map((_,i)=>t.charCodeAt(i).toString(2).padStart(16,'0'));else if(L===7&&a.every(x=>x[0]==='0'))a=a.map(x=>x.slice(1));else if(L<7){const R=X.hasRu(t)&&L===6,A=R?X.RU:X.EN;a=[...t.toUpperCase()].map(c=>A.indexOf(c)).filter(i=>i>=0).map(i=>(i+1).toString(2).padStart(L,'0'))}if(p.inv)a=a.map(x=>x.replace(/[01]/g,c=>c==='0'?'1':'0'));if(p.rev)a=[X.rev(a.join(' '))]}return a.join(' ')},
  dec:(t,p)=>{
    if(id==='bin'){
      if(/[^01\s,;:|/\\.\-_]/.test(t)){const sy=[...new Set(t.replace(/\s/g,''))];if(sy.length===2)t=t.replaceAll(sy[0],'\u0001').replaceAll(sy[1],'1').replaceAll('\u0001','0')}
      if(p.inv)t=t.replace(/[01]/g,c=>c==='0'?'1':'0');
      let g=tok(t,/[01]+/g),L=+p.bits||0;const same=g.length>1&&g.every(x=>x.length<=16)&&g.filter(x=>x.length===g[0].length).length>=g.length-1;
      if(!L&&same&&g[0].length>3)L=0;else if(!L&&g.length>1&&g.every(x=>x.length<=8&&x.length>3))L=0;else{const s=g.join('');L=L||(s.length%8===0?8:s.length%7===0?7:s.length%5===0&&s.length%8?5:8);g=X.chunk(s,L)}
      if(p.rev)g=g.map(X.rev);
      const v=g.map(x=>parseInt(x,2)),W=L||Math.max(...g.map(x=>x.length));
      if(W===5)return v.map(x=>x>=1&&x<=26?EN[x-1]:x===0?' ':'�').join('');
      if(W===6)return v.map(x=>x<33?'АБВГДЕЖЗИЙКЛМНОПРСТУФХЦЧШЩЪЫЬЭЮЯ '[x]:'�').join('');
      if(W>8)return String.fromCharCode(...v);
      return X.outb(v,p.cs)}
    let g=tok(t.replace(/0x|\\x|&#x|U\+|\\u|0o|%|\\/gi,' '),rx);
    if(g.length===1&&g[0].length>w){if(id==='dec'){const s=g[0],r=[];for(let i=0;i<s.length;){const k=s[i]==='1'||s[i]==='2'&&s.substr(i,3)<'256'&&s.length-i>2?3:2;r.push(s.substr(i,k));i+=k}g=r}else g=X.chunk(g[0],w)}
    else if(id==='hex')g=g.flatMap(x=>x.length>2&&x.length%2===0&&(x.length!==4||g.length<3||!/^0[04]/.test(x))?X.chunk(x,2):[x]);
    const v=g.map(x=>parseInt(x,b));if(!v.length||v.some(x=>x>0x10ffff))throw Error('Не нашёл чисел в этой системе счисления');
    return v.some(x=>x>255)?v.map(x=>String.fromCodePoint(x)).join(''):X.outb(v,p.cs)}});
base('bin','Двоичный код',2,8,/[01]+/g,'Нули и единицы в текст. Вместо 0 и 1 подойдут любые два знака.','Только 0 и 1, длина часто кратна 8.');
base('oct','Восьмеричный код',8,3,/[0-7]+/g,'Числа от 0 до 377 в символы.','Группы по три цифры без 8 и 9.');
base('dec','Десятичные коды символов',10,3,/\d+/g,'ASCII и Unicode: 72 101 108 в «Hel».','Числа от 32 до 126, для русских букв от 1040 до 1103.');
base('hex','Шестнадцатеричный (hex)',16,2,/[0-9a-f]+/gi,'Hex в текст. Понимает 0x, \\x, пробелы, двоеточия и цвета #rrggbb.','Только 0–9 и A–F, чётная длина.');
X.big2b=v=>{const r=[];while(v>0n){r.unshift(Number(v&255n));v>>=8n}return Uint8Array.from(r)};
X.b2big=b=>{let v=0n;for(const x of b)v=(v<<8n)|BigInt(x);return v};
const D62='0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz';
X.parseBase=(s,A,ci)=>{let v=0n;const B=BigInt(A.length);if(ci)s=s.toUpperCase();for(const c of s){const i=A.indexOf(c);if(i<0)throw Error('Знак «'+c+'» не из этого алфавита');v=v*B+BigInt(i)}return v};
X.toBase=(v,A)=>{let s='';const B=BigInt(A.length);while(v>0n){s=A[Number(v%B)]+s;v/=B}return s||A[0]};
C({id:'bignum',n:'Одно большое число в текст',cat:'code',d:'Переводит длинное число в байты. Так прячут текст в RSA и в загадках про простые числа.',h:'Очень длинное число без пробелов.',
  p:[P.num('b','Основание',10,2,62),P.cs],enc:(t,p)=>X.toBase(X.b2big(encb(t,p.cs)),D62.slice(0,p.b)),dec:(t,p)=>X.outb(X.big2b(X.parseBase(t.replace(/\s/g,''),D62.slice(0,p.b),p.b<=36)),p.cs)});
C({id:'radix',n:'Перевод систем счисления',cat:'num',d:'Каждое число списка из одной системы в другую, от 2 до 62.',p:[P.num('a','Из системы',10,2,62),P.num('b','В систему',16,2,62)],
  enc:(t,p)=>t.replace(/[0-9A-Za-z]+/g,s=>X.toBase(X.parseBase(s,D62.slice(0,p.b),p.b<=36),D62.slice(0,p.a))),dec:(t,p)=>t.replace(/[0-9A-Za-z]+/g,s=>X.toBase(X.parseBase(s,D62.slice(0,p.a),p.a<=36),D62.slice(0,p.b)))});

// ---------- BaseN ----------
const bitDec=(s,A,k)=>{let v=0,n=0;const r=[];for(const c of s){const i=A.indexOf(c);if(i<0)throw Error('Лишний знак «'+c+'»');v=(v<<k)|i;n+=k;if(n>=8){n-=8;r.push((v>>n)&255);v&=(1<<n)-1}}return Uint8Array.from(r)};
const bitEnc=(b,A,k,pad)=>{let v=0,n=0,o='';for(const x of b){v=(v<<8)|x;n+=8;while(n>=k){n-=k;o+=A[(v>>n)&((1<<k)-1)];v&=(1<<n)-1}}if(n)o+=A[(v<<(k-n))&((1<<k)-1)];if(pad)while(o.length%pad)o+='=';return o};
const B64=X.B64=EN+EN.toLowerCase()+'0123456789+/';
X.b64d=s=>bitDec(s.replace(/[\s=]/g,'').replace(/-/g,'+').replace(/_/g,'/'),B64,6);
X.b64e=b=>bitEnc(b,B64,6,4);
C({id:'b64',n:'Base64',cat:'code',d:'Самая частая кодировка в интернете. Понимает обычный и URL-вариант, можно задать свой алфавит из 64 знаков.',h:'Латиница в разном регистре, цифры, + и /, в конце часто = или ==.',
  p:[P.area('abc64','Свой алфавит (64 знака)','','Пусто = стандартный'),P.cs],
  enc:(t,p)=>{const A=p.abc64&&p.abc64.length>=64?p.abc64:B64;return bitEnc(encb(t,p.cs),A,6,4)},dec:(t,p)=>{const A=p.abc64&&p.abc64.length>=64?p.abc64:null;return X.outb(A?bitDec(t.replace(/[\s=]/g,''),A,6):X.b64d(t),p.cs)}});
const B32={std:'ABCDEFGHIJKLMNOPQRSTUVWXYZ234567',hex:'0123456789ABCDEFGHIJKLMNOPQRSTUV',crock:'0123456789ABCDEFGHJKMNPQRSTVWXYZ',z:'ybndrfg8ejkmcpqxot1uwisza345h769',geo:'0123456789bcdefghjkmnpqrstuvwxyz'};
X.b32d=(s,v='std')=>{s=s.replace(/[\s=-]/g,'');s=v==='z'||v==='geo'?s.toLowerCase():s.toUpperCase();if(v==='crock')s=s.replace(/[IL]/g,'1').replace(/O/g,'0');return bitDec(s,B32[v],5)};
C({id:'b32',n:'Base32',cat:'code',d:'Адреса .onion и коды двухфакторной защиты записаны именно так.',h:'Заглавные буквы и цифры 2–7, в конце бывает до шести знаков =.',
  p:[P.sel('v','Вариант','std',[['std','RFC 4648'],['hex','Base32hex'],['crock','Крокфорд'],['z','z-base-32'],['geo','Geohash']]),P.cs],
  enc:(t,p)=>bitEnc(encb(t,p.cs),B32[p.v],5,p.v==='std'||p.v==='hex'?8:0),dec:(t,p)=>X.outb(X.b32d(t,p.v),p.cs)});
const B58={btc:'123456789ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz',flickr:'123456789abcdefghijkmnopqrstuvwxyzABCDEFGHJKLMNPQRSTUVWXYZ',ripple:'rpshnaf39wBUDNEGHJKLM4PQRST7VWXYZ2bcdeCg65jkm8oFqi1tuvAxyz'};
const bigB=(id,n,O,d,h,zero)=>C({id,n,cat:'code',d,h,p:[P.sel('v','Вариант',O[0][0],O.map(o=>[o[0],o[1]])),P.cs],
  enc:(t,p)=>{const A=O.find(o=>o[0]===p.v)[2],b=encb(t,p.cs);let z=0;while(z<b.length&&!b[z])z++;return A[0].repeat(zero?z:0)+X.toBase(X.b2big(b),A)},
  dec:(t,p)=>{const A=O.find(o=>o[0]===p.v)[2],s=t.replace(/\s/g,'');let z=0;if(zero)while(s[z]===A[0])z++;return X.outb([...new Array(z).fill(0),...X.big2b(X.parseBase(s,A,p.v==='36'))],p.cs)}});
bigB('b58','Base58',[['btc','Bitcoin',B58.btc],['flickr','Flickr',B58.flickr],['ripple','Ripple',B58.ripple]],'Адреса криптовалют и ссылки IPFS.','Латиница и цифры без 0, O, I, l.',1);
bigB('b62','Base62 и Base36',[['62a','0–9 A–Z a–z',D62],['62b','0–9 a–z A–Z',D62.slice(0,10)+D62.slice(36)+D62.slice(10,36)],['62c','A–Z a–z 0–9',D62.slice(10)+D62.slice(0,10)],['36','Base36',D62.slice(0,36)]],'Короткие ссылки и идентификаторы.','Только буквы и цифры, без + и /.');
const A45='0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZ $%*+-./:';
C({id:'b45',n:'Base45',cat:'code',d:'Кодировка для QR-кодов.',h:'Заглавные, цифры, пробел и $%*+-./:',p:[P.cs],
  enc:(t,p)=>{const b=encb(t,p.cs);let o='';for(let i=0;i<b.length;i+=2){if(i+1<b.length){const v=b[i]*256+b[i+1];o+=A45[v%45]+A45[(v/45|0)%45]+A45[v/2025|0]}else o+=A45[b[i]%45]+A45[b[i]/45|0]}return o},
  dec:(t,p)=>{const v=[...t.replace(/[\r\n]/g,'')].map(c=>{const i=A45.indexOf(c);if(i<0)throw Error('Лишний знак «'+c+'»');return i}),r=[];for(let i=0;i<v.length;i+=3){if(i+2<v.length){const x=v[i]+v[i+1]*45+v[i+2]*2025;if(x>65535)throw Error('Это не Base45');r.push(x>>8,x&255)}else{const x=v[i]+(v[i+1]||0)*45;if(x>255)throw Error('Это не Base45');r.push(x)}}return X.outb(r,p.cs)}});
const Z85='0123456789abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ.-:+=^!/*?&<>()[]{}@%$#',A85=String.fromCharCode(...X.range(85).map(i=>i+33)),R85='0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz!#$%&()*+-;<=>?@^_`{|}~';
const T85={a:A85,z:Z85,r:R85};
X.b85d=(t,v='a')=>{const A=T85[v];let s=t.replace(/\s/g,'').replace(/^<~/,'').replace(/~>$/,'');if(v==='a')s=s.replace(/z/g,'!!!!!');const r=[];for(let i=0;i<s.length;i+=5){let g=s.substr(i,5),n=g.length;if(n===1)throw Error('Лишний последний знак');let x=0;for(let k=0;k<5;k++){const j=k<n?A.indexOf(g[k]):84;if(j<0)throw Error('Лишний знак «'+g[k]+'»');x=x*85+j}if(x>=2**32)throw Error('Это не Base85');const b=[x>>>24,x>>>16&255,x>>>8&255,x&255].map(q=>q&255);r.push(...b.slice(0,n-1))}return Uint8Array.from(r)};
C({id:'b85',n:'Ascii85, Base85, Z85',cat:'code',d:'Плотная кодировка из PDF, Git и ZeroMQ.',h:'Много разных знаков препинания, иногда в скобках <~ ~>.',p:[P.sel('v','Вариант','a',[['a','Ascii85 (Adobe)'],['z','Z85'],['r','RFC 1924 (Git, Python b85)']]),P.cs],
  enc:(t,p)=>{const A=T85[p.v],b=encb(t,p.cs);let o='';for(let i=0;i<b.length;i+=4){const n=Math.min(4,b.length-i);let x=0;for(let k=0;k<4;k++)x=x*256+(b[i+k]||0);if(p.v==='a'&&!x&&n===4){o+='z';continue}let g='';for(let k=0;k<5;k++){g=A[x%85]+g;x=Math.floor(x/85)}o+=g.slice(0,n+1)}return o},
  dec:(t,p)=>X.outb(X.b85d(t,p.v),p.cs)});
const A91='ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789!#$%&()*+,./:;<=>?@[]^_`{|}~"';
X.b91d=t=>{let v=-1,b=0,n=0;const r=[];for(const c of t){const i=A91.indexOf(c);if(i<0){if(/\s/.test(c))continue;throw Error('Лишний знак «'+c+'»')}if(v<0)v=i;else{v+=i*91;b|=v<<n;n+=(v&8191)>88?13:14;do{r.push(b&255);b>>=8;n-=8}while(n>7);v=-1}}if(v>-1)r.push((b|v<<n)&255);return Uint8Array.from(r)};
C({id:'b91',n:'Base91',cat:'code',d:'Ещё плотнее, чем Base85.',h:'Почти все печатные знаки, кроме пробела, дефиса, обратной черты и апострофа.',p:[P.cs],
  enc:(t,p)=>{let b=0,n=0,o='';for(const x of encb(t,p.cs)){b|=x<<n;n+=8;if(n>13){let v=b&8191;if(v>88){b>>=13;n-=13}else{v=b&16383;b>>=14;n-=14}o+=A91[v%91]+A91[v/91|0]}}if(n){o+=A91[b%91];if(n>7||b>90)o+=A91[b/91|0]}return o},dec:(t,p)=>X.outb(X.b91d(t),p.cs)});
const A92='!#$%&\'()*+,-./0123456789:;<=>?@ABCDEFGHIJKLMNOPQRSTUVWXYZ[\\]^_abcdefghijklmnopqrstuvwxyz{|}';
C({id:'b92',n:'Base92',cat:'code',d:'Редкая кодировка на 91 знак.',p:[P.cs],
  enc:(t,p)=>{let s=Array.from(encb(t,p.cs),x=>x.toString(2).padStart(8,'0')).join(''),o='';if(!s)return'~';while(s.length>=13){const v=parseInt(s.slice(0,13),2);o+=A92[v/91|0]+A92[v%91];s=s.slice(13)}if(s)if(s.length<7)o+=A92[parseInt(s.padEnd(6,'0'),2)];else{const v=parseInt(s.padEnd(13,'0'),2);o+=A92[v/91|0]+A92[v%91]}return o},
  dec:(t,p)=>{t=t.replace(/\s/g,'');if(t==='~')return'';let s='';const q=c=>{const i=A92.indexOf(c);if(i<0)throw Error('Лишний знак «'+c+'»');return i};for(let i=0;i<t.length;i+=2)s+=i+1<t.length?(q(t[i])*91+q(t[i+1])).toString(2).padStart(13,'0'):q(t[i]).toString(2).padStart(6,'0');return X.outb(X.chunk(s,8).filter(x=>x.length===8).map(x=>parseInt(x,2)),p.cs)}});
C({id:'b100',n:'Base100 (эмодзи)',cat:'code',d:'Каждый байт записан одним эмодзи.',h:'Сплошные эмодзи без смысла.',p:[P.cs],enc:(t,p)=>Array.from(encb(t,p.cs),x=>String.fromCodePoint(0x1F3F7+x)).join(''),dec:(t,p)=>{const r=[...t].map(c=>c.codePointAt(0)-0x1F3F7).filter(x=>x>=0&&x<256);if(!r.length)throw Error('Нет эмодзи из набора Base100');return X.outb(r,p.cs)}});

// ---------- веб и почта ----------
C({id:'url',n:'URL-кодирование',cat:'code',d:'%D0%9F в «П».',h:'Знаки % и две цифры или буквы после них.',p:[P.cs],enc:t=>encodeURIComponent(t),dec:(t,p)=>X.outb(X.u8(t.replace(/\+/g,' ')).reduce((r,x,i,a)=>{if(r.s){r.s--;return r}if(x===37){const h=parseInt(String.fromCharCode(a[i+1]||0,a[i+2]||0),16);if(h>=0&&/[0-9a-f]/i.test(String.fromCharCode(a[i+2]||0))){r.b.push(h);r.s=2;return r}}r.b.push(x);return r},{b:[],s:0}).b,p.cs)});
const HE={amp:'&',lt:'<',gt:'>',quot:'"',apos:"'",nbsp:' ',laquo:'«',raquo:'»',mdash:'—',ndash:'–',hellip:'…',copy:'©',deg:'°',bull:'•',middot:'·',times:'×'};
C({id:'html',n:'HTML-сущности',cat:'code',d:'&#1055; и &amp;amp; в обычные знаки.',h:'Много & и ;',enc:t=>[...t].map(c=>`&#${c.codePointAt(0)};`).join(''),dec:t=>t.replace(/&#x([0-9a-f]+);?/gi,(_,h)=>String.fromCodePoint(parseInt(h,16))).replace(/&#(\d+);?/g,(_,h)=>String.fromCodePoint(+h)).replace(/&(\w+);/g,(m,e)=>HE[e]??m)});
C({id:'uni',n:'Юникод-последовательности',cat:'code',d:'\\u041F, U+041F, \\x41, \\101 в символы.',h:'Повторяются \\u, U+ или \\x.',enc:t=>Array.from({length:t.length},(_,i)=>'\\u'+t.charCodeAt(i).toString(16).padStart(4,'0')).join(''),
  dec:t=>{let u=t.replace(/\\u\{([0-9a-f]+)\}/gi,(_,h)=>String.fromCodePoint(parseInt(h,16))).replace(/(?:\\u|%u)([0-9a-f]{4})/gi,(_,h)=>String.fromCharCode(parseInt(h,16))).replace(/U\+([0-9a-f]{4,6})\s?/gi,(_,h)=>String.fromCodePoint(parseInt(h,16)));
    return u.replace(/(?:\\x[0-9a-f]{2})+/gi,m=>X.outb(X.unhex(m))).replace(/(?:\\[0-3][0-7]{2})+/g,m=>X.outb(m.slice(1).split('\\').map(x=>parseInt(x,8)))).replace(/\\n/g,'\n').replace(/\\t/g,'\t')}});
C({id:'qp',n:'Quoted-Printable',cat:'code',d:'Кодировка писем: =D0=9F.',h:'Знак = и две шестнадцатеричные цифры.',p:[P.cs],enc:(t,p)=>Array.from(encb(t,p.cs),x=>x>126||x<32||x===61?'='+x.toString(16).toUpperCase().padStart(2,'0'):String.fromCharCode(x)).join(''),
  dec:(t,p)=>{t=t.replace(/=\r?\n/g,'');const r=[];const b=X.u8(t);for(let i=0;i<b.length;i++){const h=b[i]===61?parseInt(String.fromCharCode(b[i+1]||0,b[i+2]||0),16):NaN;if(h>=0){r.push(h);i+=2}else r.push(b[i])}return X.outb(r,p.cs)}});
const pyAd=(d,n,f)=>{d=f?Math.floor(d/700):d>>1;d+=Math.floor(d/n);let k=0;while(d>455){d=Math.floor(d/35);k+=36}return k+Math.floor(36*d/(d+38))};
const pyD=s=>{let n=128,i=0,b=72;const d=s.lastIndexOf('-'),o=d>0?[...s.slice(0,d)].map(c=>c.codePointAt(0)):[];for(let j=d>0?d+1:0;j<s.length;){const old=i;let w=1;for(let k=36;;k+=36){const c=s.charCodeAt(j++),g=c>47&&c<58?c-22:c>64&&c<91?c-65:c>96&&c<123?c-97:99;if(g>35)throw Error('Это не Punycode');i+=g*w;const t=k<=b?1:k>=b+26?26:k-b;if(g<t)break;w*=36-t}const L=o.length+1;b=pyAd(i-old,L,old===0);n+=Math.floor(i/L);i%=L;o.splice(i++,0,n)}return String.fromCodePoint(...o)};
const pyE=s=>{const c=[...s].map(x=>x.codePointAt(0)),a=c.filter(x=>x<128);let o=String.fromCharCode(...a),h=a.length;const B=h;if(B)o+='-';let n=128,d=0,b=72;const dg=x=>String.fromCharCode(x<26?x+97:x+22);while(h<c.length){const m=Math.min(...c.filter(x=>x>=n));d+=(m-n)*(h+1);n=m;for(const x of c){if(x<n)d++;if(x===n){let q=d;for(let k=36;;k+=36){const t=k<=b?1:k>=b+26?26:k-b;if(q<t)break;o+=dg(t+(q-t)%(36-t));q=Math.floor((q-t)/(36-t))}o+=dg(q);b=pyAd(d,h+1,h===B);d=0;h++}}d++;n++}return o};
C({id:'puny',n:'Punycode (xn--)',cat:'code',d:'Адреса сайтов с нелатинскими буквами.',h:'Начинается с xn--.',enc:t=>t.replace(/[^\s./:]+/g,w=>/[^\x00-\x7f]/.test(w)?'xn--'+pyE(w.toLowerCase()):w),dec:t=>/xn--/i.test(t)?t.replace(/xn--([a-z0-9-]+)/gi,(_,w)=>pyD(w)):pyD(t.trim())});
const uu=(t,f)=>{const r=[];for(const l of t.split(/\r?\n/)){if(!l||/^(begin|end|`)/.test(l)&&!/^`.+/.test(l))continue;const n=f(l[0]);if(!(n>0&&n<=45)||l.length<1+Math.ceil(n/3)*4-3)continue;const q=[];for(let i=1;i<l.length;i+=4){const v=[0,1,2,3].map(k=>i+k<l.length?f(l[i+k]):0);q.push(v[0]<<2|v[1]>>4,(v[1]&15)<<4|v[2]>>2,(v[2]&3)<<6|v[3])}r.push(...q.slice(0,n))}if(!r.length)throw Error('Не похоже на эту кодировку');return Uint8Array.from(r.map(x=>x&255))};
const uue=(b,g)=>{let o='';for(let i=0;i<b.length;i+=45){const c=b.slice(i,i+45);o+=g(c.length);for(let k=0;k<c.length;k+=3){const[x,y=0,z=0]=c.slice(k,k+3);o+=g(x>>2)+g((x&3)<<4|y>>4)+g((y&15)<<2|z>>6)+g(z&63)}o+='\n'}return o};
const XXA='+-0123456789'+EN+EN.toLowerCase();
C({id:'uu',n:'UUencode и XXencode',cat:'code',d:'Старые почтовые кодировки файлов.',h:'Строки по 61 знаку, первая вида begin 644 имя.',p:[P.sel('v','Вариант','u',[['u','UU'],['x','XX']]),P.cs],
  enc:(t,p)=>'begin 644 file.txt\n'+uue(encb(t,p.cs),p.v==='u'?v=>v?String.fromCharCode(v+32):'`':v=>XXA[v])+(p.v==='u'?'`':'+')+'\nend',dec:(t,p)=>X.outb(uu(t,p.v==='u'?c=>(c.charCodeAt(0)-32)&63:c=>XXA.indexOf(c)),p.cs)});
C({id:'yenc',n:'yEnc',cat:'code',d:'Кодировка групп новостей: каждый байт сдвинут на 42.',p:[P.cs],enc:(t,p)=>X.bytes2lat(encb(t,p.cs).map(x=>(x+42)&255)).replace(/[\0\n\r=]/g,c=>'='+String.fromCharCode((c.charCodeAt(0)+64)&255)),
  dec:(t,p)=>{const s=t.split(/\r?\n/).filter(l=>!/^=y(begin|part|end)/.test(l)).join(''),r=[];for(let i=0;i<s.length;i++){let c=s.charCodeAt(i);if(c===61)c=s.charCodeAt(++i)-64;r.push((c-42)&255)}return X.outb(r,p.cs)}});
C({id:'jwt',n:'JWT-токен',cat:'mod',d:'Показывает заголовок и содержимое токена eyJ….',h:'Три части через точку, начинается с eyJ.',dec:t=>{const a=t.trim().split('.');if(a.length<2)throw Error('В токене должно быть две или три части через точку');return a.slice(0,2).map(x=>{const s=X.b2s(X.b64d(x));try{return JSON.stringify(JSON.parse(s),null,2)}catch{return s}}).join('\n\n')+(a[2]?'\n\nПодпись (hex): '+X.hex(X.b64d(a[2])):'')}});
C({id:'moji',n:'Кракозябры',cat:'code',d:'Чинит текст, открытый не в той кодировке. Перебирает пары и показывает лучший вариант.',h:'РџСЂРёРІРµС‚, Ïðèâåò, оПХБЕР.',
  dec:t=>X.mojibake(t)[0]?.[1]||t});
X.mojibake=t=>{const E=['windows-1251','koi8-r','ibm866','latin1','windows-1252','iso-8859-5','x-mac-cyrillic'],r=[];const mp={};
  for(const e of E){const m=mp[e]=new Map();if(e==='latin1'){for(let i=0;i<256;i++)m.set(String.fromCharCode(i),i)}else{const d=new TextDecoder(e);for(let i=0;i<256;i++)m.set(d.decode(Uint8Array.of(i)),i)}}
  for(const a of E){const b=[];let ok=0;for(const c of t){const v=mp[a].get(c);if(v===undefined)b.push(63);else{b.push(v);ok++}}if(ok<t.length*.9)continue;const u=Uint8Array.from(b);
    for(const e of['utf-8',...E]){if(e===a||e==='latin1')continue;let s;try{s=new TextDecoder(e,{fatal:true}).decode(u)}catch{if(e!=='utf-8')continue;s=new TextDecoder(e).decode(u);if((s.match(/�/g)||[]).length>s.length*.1)continue}const q=X.rate(s);r.push([q.ev-(s.match(/[^а-яёa-z0-9\s.,!?:;()"«»—\-]/gi)||[]).length*.6,s,`${a==='latin1'?'Latin-1':a} → ${e}`])}}
  return r.sort((a,b)=>b[0]-a[0])};

// ---------- азбуки ----------
const word=(t,f)=>t.split(/(\s+)/).map(f).join('');
C({id:'a1z26',n:'Номера букв (A=1)',cat:'sign',d:'Каждая буква записана порядковым номером: 1=А, 2=Б или 1=A, 2=B.',h:'Числа до 26 (латиница) или до 33 (кириллица).',ex:'8 5 12 12 15',
  p:[{...P.abc,v:'auto'},P.abcx,P.num('from','Первая буква имеет номер',1,-9,99),P.bool('back','Нумерация с конца',false)],
  enc:(t,p)=>{const A=X.al(p,t);return X.fix(t,A).toUpperCase().split(/\s+/).map(w=>[...w].map(c=>A.indexOf(c)).filter(i=>i>=0).map(i=>(p.back?A.length-1-i:i)+p.from).join('-')).join(' ')},
  dec:(t,p)=>{const g=t.split(/([^\d]+)/),m=Math.max(...X.nums(t).map(Math.abs));const one=A=>g.map((x,i)=>{if(i%2)return /\n/.test(x)?'\n':/[/|]|\s{2,}/.test(x)||(/^\s+$/.test(x)&&/\d-\d|\d,\d(?!\s)|\d\.\d/.test(t))?' ':'';if(!x)return'';const v=+x-p.from;return v>=0&&v<A.length?A[p.back?A.length-1-v:v]:x==='0'?' ':'�'}).join('');
    if(p.abc!=='auto')return one(X.al(p,t));const c=[EN,RU,RU32].filter(A=>m-p.from<A.length||A===RU).map(one);return c.map(s=>[X.rate(s).ev-(s.match(/�/g)||[]).length*3,s]).sort((a,b)=>b[0]-a[0])[0][1]}});
const bacA=['ABCDEFGHIKLMNOPQRSTUWXYZ',EN];
X.bacon=(b,v)=>X.chunk(b,5).filter(x=>x.length===5).map(x=>(v==='24'?bacA[0]:EN)[parseInt(x,2)]??'�').join('');
C({id:'bacon',n:'Шифр Бэкона',cat:'sign',d:'Пять знаков двух видов на букву. Знаки могут прятаться в регистре букв обычного текста.',h:'Два вида знаков, длина кратна 5, либо текст с ЗаГлаВныМи вперемешку.',ex:'AABBB AABAA ABABB ABABB ABBBA',
  p:[P.sel('v','Алфавит','26',[['26','26 букв'],['24','24 буквы (I=J, U=V)']]),P.sel('how','Как различать два вида','auto',[['auto','Авто'],['case','Регистр букв'],['half','Первая и вторая половина алфавита'],['two','Два разных знака']]),P.bool('inv','Поменять A и B',false)],
  enc:(t,p)=>X.only(t,EN).split('').map(c=>{const i=p.v==='24'?bacA[0].indexOf(c==='J'?'I':c==='V'?'U':c):EN.indexOf(c);return i.toString(2).padStart(5,'0').replace(/0/g,p.inv?'B':'A').replace(/1/g,p.inv?'A':'B')}).join(' '),
  dec:(t,p)=>{let h=p.how;const L=[...t].filter(c=>/[\p{L}\p{N}]/u.test(c)),two=new Set([...t.replace(/\s/g,'')]);if(h==='auto')h=two.size===2?'two':L.some(c=>c!==c.toLowerCase())&&L.some(c=>c!==c.toUpperCase())?'case':'half';
    let b;if(h==='two'){const[a]=[...two].sort();b=[...t.replace(/\s/g,'')].map(c=>c===a?'0':'1').join('')}else if(h==='case')b=L.filter(c=>c.toLowerCase()!==c.toUpperCase()).map(c=>X.isUp(c)?'1':'0').join('');else{const A=X.hasRu(t)?RU:EN;b=X.idx(t,A).map(i=>i<A.length/2?'0':'1').join('')}
    if(p.inv)b=b.replace(/./g,c=>c==='0'?'1':'0');return X.bacon(b,p.v)}});
const IT='\0E\nA SIU\rDRJNFCKTZLWHYPQOBG\u000eMXV\u000f',IF="\x003\n- '87\r$4\u0007,!:(5+)2£6019?&\u000e./=\u000f",MR2='\0Е\nА СИУ\rДРЙНФЦКТЗЛВХЫПЯОБГ\u000eМЬЖ\u000f',MF="\x003\n- '87\r\u00054Ю,Э:(5+)2Щ6019?Ш\u000e./=\u000f";
C({id:'baudot',n:'Код Бодо (телетайп)',cat:'sign',d:'Пятибитный телеграфный код ITA2 и советский МТК-2.',h:'Биты группами по 5 или числа до 31.',
  p:[P.sel('v','Таблица','ita2',[['ita2','ITA2 (латиница)'],['mtk2','МТК-2 (кириллица)']]),P.bool('rev','Обратный порядок бит',false)],
  enc:(t,p)=>{const L=p.v==='mtk2'?MR2:IT,G=p.v==='mtk2'?MF:IF;let f=0;const r=[];for(const c of t.toUpperCase().replace(/Ч/g,'4').replace(/Ё/g,'Е').replace(/Ъ/g,'Ь')){let i=L.indexOf(c),j=G.indexOf(c);if(i>=0&&i!==27&&i!==31){if(f&&j!==i){r.push(p.v==='mtk2'?0:31);f=0}r.push(i)}else if(j>=0){if(!f){r.push(27);f=1}r.push(j)}}return r.map(x=>{const s=x.toString(2).padStart(5,'0');return p.rev?X.rev(s):s}).join(' ')},
  dec:(t,p)=>{let v=/^[01\s]+$/.test(t)?X.chunk(t.replace(/\s/g,''),5).filter(x=>x.length===5):X.nums(t).map(x=>x.toString(2).padStart(5,'0'));if(p.rev)v=v.map(X.rev);const L=p.v==='mtk2'?MR2:IT,G=p.v==='mtk2'?MF:IF;let f=0,o='';for(const s of v){const i=parseInt(s,2);if(i>31)throw Error('Числа должны быть не больше 31');if(i===27)f=1;else if(i===31||i===0)f=0;else o+=(f?G:L)[i]}o=o.replace(/\r/g,'');return p.v==='mtk2'?o.replace(/(?<=[А-Я])4|4(?=[А-Я])/g,'Ч'):o}});
const BE='⠁⠃⠉⠙⠑⠋⠛⠓⠊⠚⠅⠇⠍⠝⠕⠏⠟⠗⠎⠞⠥⠧⠺⠭⠽⠵',BR='⠁⠃⠺⠛⠙⠑⠡⠚⠵⠊⠯⠅⠇⠍⠝⠕⠏⠗⠎⠞⠥⠋⠓⠉⠟⠱⠭⠷⠮⠾⠪⠳⠫',BP={'⠂':',','⠲':'.','⠦':'?','⠖':'!','⠤':'-','⠒':':','⠆':';','⠄':"'"};
X.BRA={en:BE,ru:BR};
C({id:'braille',n:'Брайль',cat:'sign',d:'Знаки ⠓⠑⠇⠇⠕, номера точек (125 15 123) или шесть бит на знак.',h:'Символы ⠁…⠿ или группы цифр от 1 до 6 без повторов.',ex:'⠓⠑⠇⠇⠕',
  p:[P.sel('lang','Язык','auto',[['auto','Авто'],['en','Английский'],['ru','Русский']])],
  enc:(t,p)=>{const r=p.lang==='ru'||p.lang==='auto'&&X.hasRu(t),A=r?RU:EN,B=r?BR:BE;let d=false;return[...t.toUpperCase()].map(c=>{if(/\d/.test(c)){const s=(d?'':'⠼')+BE[(+c+9)%10];d=true;return s}d=false;const i=A.indexOf(c);return i>=0?B[i]:c===' '?'⠀':Object.keys(BP).find(k=>BP[k]===c)||c}).join('')},
  dec:(t,p)=>{let s=t;if(!/[⠀-⣿]/.test(s)){if(/^[01\s]+$/.test(s))s=X.chunk(s.replace(/\s/g,''),6).map(b=>String.fromCharCode(0x2800+[...b].reduce((a,c,i)=>a+(+c<<i),0))).join('');else s=s.split(/\s*[/|]\s*|\s{2,}/).map(w=>w.split(/[\s,;]+/).map(g=>String.fromCharCode(0x2800+[...g.replace(/\D/g,'')].reduce((a,c)=>a|1<<(+c-1),0))).join('')).join(' ')}
    const one=l=>{const A=l==='ru'?RU:EN,B=l==='ru'?BR:BE;let n=false;return[...s].map(c=>{if(c==='⠼'){n=true;return''}if(c==='⠠')return'';const i=B.indexOf(c);if(n){const k=BE.indexOf(c);if(k>=0&&k<10)return String((k+1)%10);n=false}return c==='⠀'||c===' '?' ':i>=0?A[i]:BP[c]||c}).join('')};
    if(p.lang!=='auto')return one(p.lang);const a=one('en'),b=one('ru');return X.rate(b).ev>X.rate(a).ev+.5?b:a}});
const MTE=['','','ABC','DEF','GHI','JKL','MNO','PQRS','TUV','WXYZ'],MTR=['','','АБВГ','ДЕЖЗ','ИЙКЛ','МНОП','РСТУ','ФХЦЧ','ШЩЪЫ','ЬЭЮЯ'];
C({id:'multitap',n:'Кнопки телефона',cat:'sign',d:'Набор букв повторным нажатием: 44 33 555 555 666 = HELLO.',h:'Группы одинаковых цифр от 2 до 9.',ex:'44 33 555 555 666',
  p:[P.sel('lang','Язык','auto',[['auto','Авто'],['en','Английский'],['ru','Русский']])],
  enc:(t,p)=>{const T=p.lang==='ru'||p.lang==='auto'&&X.hasRu(t)?MTR:MTE;return[...t.toUpperCase().replace(/Ё/g,'Е')].map(c=>{if(c===' ')return'0';const k=T.findIndex(s=>s.includes(c));return k>0?String(k).repeat(T[k].indexOf(c)+1):''}).filter(Boolean).join(' ')},
  dec:(t,p)=>{const one=T=>(t.match(/([2-9])\1*|0|\s{2,}|\//g)||[]).map(g=>/[2-9]/.test(g)?T[+g[0]][(g.length-1)%T[+g[0]].length]:' ').join('');if(p.lang!=='auto')return one(p.lang==='ru'?MTR:MTE);const a=one(MTE),b=one(MTR);return X.rate(b).ev>X.rate(a).ev?b:a}});
C({id:'t9',n:'Т9 (одно нажатие на букву)',cat:'sign',d:'По словарю подбирает слова к набору цифр: 43556 = HELLO.',h:'Группы разных цифр 2–9, похожие по длине на слова.',ex:'43556 96753',
  p:[P.sel('lang','Язык','en',[['en','Английский'],['ru','Русский']])],
  enc:(t,p)=>{const T=p.lang==='ru'?MTR:MTE;return[...t.toUpperCase().replace(/Ё/g,'Е')].map(c=>c===' '?' ':String(T.findIndex(s=>s.includes(c)))).join('')},
  dec:(t,p)=>{const L=X.lm(p.lang),T=(p.lang==='ru'?MTR:MTE).map(s=>s.toLowerCase());const m=X['_t9'+p.lang]||(X['_t9'+p.lang]=(()=>{const m=new Map(),q={};T.forEach((s,i)=>[...s].forEach(c=>q[c]=i));for(const w of L.words){const k=[...w].map(c=>q[c]).join('');if(!m.has(k))m.set(k,[]);if(m.get(k).length<6)m.get(k).push(w)}return m})());return t.replace(/[2-9]+/g,d=>{const w=m.get(d);return w?w.length>1?w[0]+' ('+w.slice(1).join(', ')+')':w[0]:'['+d+']'})}});
const QW="qwertyuiop[]asdfghjkl;'zxcvbnm,./`QWERTYUIOP{}ASDFGHJKL:\"ZXCVBNM<>?~@#$^&",YC='йцукенгшщзхъфывапролджэячсмитьбю.ёЙЦУКЕНГШЩЗХЪФЫВАПРОЛДЖЭЯЧСМИТЬБЮ,Ё"№;:?',DV="',.pyfgcrl/=aoeuidhtns-;qjkxbmwvz`\"<>PYFGCRL?+AOEUIDHTNS_:QJKXBMWVZ~";
const swp=(t,a,b)=>[...t].map(c=>{const i=a.indexOf(c);return i>=0&&i<b.length?b[i]:c}).join('');
C({id:'layout',n:'Раскладка ЙЦУКЕН и QWERTY',cat:'text',d:'Текст, набранный не в той раскладке: ghbdtn = привет.',h:'Бессмысленная латиница с ; [ и запятыми внутри слов.',ex:'ghbdtn',enc:t=>swp(t,YC,QW),dec:t=>(t.match(/[а-яё]/gi)||[]).length>(t.match(/[a-z]/gi)||[]).length?swp(t,YC,QW):swp(t,QW,YC)});
C({id:'dvorak',n:'Раскладка Дворака',cat:'text',d:'Клавиши QWERTY в раскладке Dvorak и обратно.',enc:t=>swp(t,QW.slice(0,68),DV),dec:t=>swp(t,DV,QW.slice(0,68))});
const KR=['1234567890','qwertyuiop','asdfghjkl','zxcvbnm'],KRR=['1234567890','йцукенгшщзхъ','фывапролджэ','ячсмитьбю'];
const ksh=(t,n)=>[...t].map(c=>{const l=c.toLowerCase();for(const r of[...KR,...KRR]){const i=r.indexOf(l);if(i>=0){const x=r[mod(i+n,r.length)];return c===l?x:x.toUpperCase()}}return c}).join('');
C({id:'kshift',n:'Сдвиг по клавиатуре',cat:'text',d:'Каждая буква заменена соседней клавишей.',p:[P.num('n','Сдвиг вправо',1,-11,11)],enc:(t,p)=>ksh(t,p.n),dec:(t,p)=>ksh(t,-p.n),brute:t=>[-3,-2,-1,1,2,3].map(n=>({l:'сдвиг '+n,t:ksh(t,-n),p:{n}}))});
const NA='Alfa Bravo Charlie Delta Echo Foxtrot Golf Hotel India Juliett Kilo Lima Mike November Oscar Papa Quebec Romeo Sierra Tango Uniform Victor Whiskey X-ray Yankee Zulu'.split(' '),NR='Анна,Борис,Василий,Григорий,Дмитрий,Елена,Ёлка,Женя,Зинаида,Иван,Иван краткий,Константин,Леонид,Михаил,Николай,Ольга,Павел,Роман,Семён,Татьяна,Ульяна,Фёдор,Харитон,Цапля,Человек,Шура,Щука,Твёрдый знак,Еры,Мягкий знак,Эхо,Юрий,Яков'.split(',');
C({id:'nato',n:'Фонетический алфавит',cat:'sign',d:'Alfa Bravo Charlie или Анна Борис Василий.',ex:'Hotel Echo Lima Lima Oscar',enc:t=>[...t.toUpperCase()].map(c=>{const i=EN.indexOf(c),j=RU.indexOf(c);return i>=0?NA[i]:j>=0?NR[j]:c===' '?'/':c}).join(' '),
  dec:t=>t.replace(/иван краткий/gi,'Йй').replace(/тв[её]рдый знак/gi,'Ъъ').replace(/мягкий знак/gi,'Ьь').replace(/\bеры\b/gi,'Ыы').split(/\n|\//).map(l=>l.trim().split(/[\s,]+/).map(w=>/^еры$/i.test(w)?'Ы':(w[0]||'').toUpperCase()).join('')).join(' ')});
const ro=n=>{let o='';for(const[v,s]of[[1000,'M'],[900,'CM'],[500,'D'],[400,'CD'],[100,'C'],[90,'XC'],[50,'L'],[40,'XL'],[10,'X'],[9,'IX'],[5,'V'],[4,'IV'],[1,'I']])while(n>=v){o+=s;n-=v}return o},ri=s=>{const m={I:1,V:5,X:10,L:50,C:100,D:500,M:1000};let r=0;for(let i=0;i<s.length;i++){const a=m[s[i]],b=m[s[i+1]]||0;r+=a<b?-a:a}return r};
C({id:'roman',n:'Римские числа',cat:'num',d:'MMXXIV = 2024 и обратно.',ex:'MMXXIV',enc:t=>t.replace(/\d+/g,d=>+d<4e4?ro(+d):d),dec:t=>t.toUpperCase().replace(/[IVXLCDM]+/g,ri)});
const EL='H He Li Be B C N O F Ne Na Mg Al Si P S Cl Ar K Ca Sc Ti V Cr Mn Fe Co Ni Cu Zn Ga Ge As Se Br Kr Rb Sr Y Zr Nb Mo Tc Ru Rh Pd Ag Cd In Sn Sb Te I Xe Cs Ba La Ce Pr Nd Pm Sm Eu Gd Tb Dy Ho Er Tm Yb Lu Hf Ta W Re Os Ir Pt Au Hg Tl Pb Bi Po At Rn Fr Ra Ac Th Pa U Np Pu Am Cm Bk Cf Es Fm Md No Lr Rf Db Sg Bh Hs Mt Ds Rg Cn Nh Fl Mc Lv Ts Og'.split(' ');X.EL=EL;
C({id:'elem',n:'Таблица Менделеева',cat:'sign',d:'Номера элементов в символы и обратно: 6 8 7 = C O N.',h:'Числа до 118 или слова из символов элементов.',ex:'52 8',enc:t=>{const low=X.only(t,EN).toLowerCase(),f=i=>{if(i>=low.length)return[];for(const k of[2,1]){const e=EL.findIndex(x=>x.toLowerCase()===low.substr(i,k)&&x.length===k);if(e>=0){const r=f(i+k);if(r)return[e+1,...r]}}return null};const r=low.length<80&&f(0);if(!r)throw Error('Это слово нельзя сложить из символов элементов');return r.join(' ')},dec:t=>/\d/.test(t)?t.replace(/\d+/g,d=>EL[d-1]||'�').replace(/([A-Za-z�]) (?=[A-Z�])/g,'$1'):(t.match(/[A-Z][a-z]?/g)||[]).map(e=>EL.indexOf(e)+1||'?').join(' ')});
const CO='TCAG',AA='FFLLSSSSYY**CC*WLLLLPPPPHHQQRRRRIIIMTTTTNNKKSSRRVVVVAAAADDEEGGGG';
C({id:'codon',n:'Генетический код',cat:'sign',d:'Тройки нуклеотидов в аминокислоты: ATG = M.',h:'Только A, C, G, T (или U).',enc:t=>[...X.only(t,EN)].map(c=>{const i=AA.indexOf(c);return i<0?'???':CO[i>>4]+CO[i>>2&3]+CO[i&3]}).join(' '),dec:t=>X.chunk(t.toUpperCase().replace(/U/g,'T').replace(/[^ACGT]/g,''),3).filter(x=>x.length===3).map(c=>AA[CO.indexOf(c[0])*16+CO.indexOf(c[1])*4+CO.indexOf(c[2])]).join('')});
C({id:'dna4',n:'Четыре буквы как биты (ДНК)',cat:'code',d:'A, C, G, T как пары бит 00, 01, 10, 11. Порядок можно менять, перебор покажет все 24.',h:'Только A, C, G, T, длина кратна 4.',p:[{k:'o',n:'Порядок для 00 01 10 11',t:'text',v:'ACGT'}],
  enc:(t,p)=>Array.from(X.u8(t),b=>[6,4,2,0].map(s=>p.o[b>>s&3]).join('')).join(''),dec:(t,p)=>{const s=[...t.toUpperCase()].filter(c=>p.o.includes(c)).map(c=>p.o.indexOf(c));return X.outb(X.chunk(s,4).filter(x=>x.length===4).map(q=>q[0]<<6|q[1]<<4|q[2]<<2|q[3]))},
  brute:t=>{const S=X.uniq(t.toUpperCase().replace(/\s/g,'')).padEnd(4,'?').slice(0,4),r=[];const pm=(a,b)=>{if(!b.length)r.push(a);else for(let i=0;i<b.length;i++)pm(a+b[i],b.slice(0,i)+b.slice(i+1))};pm('',S);return r.map(o=>({l:o,t:X.by.dna4.dec(t,{o}),p:{o}}))}});
C({id:'gray',n:'Код Грея',cat:'num',d:'Двоичные группы в коде Грея в обычные числа.',p:[P.sel('o','Показать','txt',[['txt','Как текст'],['num','Как числа']]),P.num('w','Бит в группе',8,2,32)],enc:(t,p)=>Array.from(p.o==='num'?X.nums(t):X.u8(t),x=>(x^x>>1).toString(2).padStart(p.w,'0')).join(' '),dec:(t,p)=>{let g=t.match(/[01]+/g)||[];if(g.length===1)g=X.chunk(g[0],p.w);const v=g.map(s=>{let r=0,b=0;for(const c of s){b^=+c;r=r*2+b}return r});return p.o==='num'?v.join(' '):X.outb(v)}});
C({id:'bcd',n:'BCD (двоично-десятичный)',cat:'num',d:'Каждые 4 бита это одна цифра.',p:[],enc:t=>(t.match(/\d/g)||[]).map(d=>(+d).toString(2).padStart(4,'0')).join(' '),dec:t=>X.chunk(t.replace(/[^01]/g,''),4).map(b=>{const v=parseInt(b,2);return v<10?v:'?'}).join('')});
C({id:'manch',n:'Манчестерский код',cat:'code',d:'Каждый бит записан парой 01 или 10.',p:[P.bool('ieee','По IEEE (1 = 01)',true)],enc:(t,p)=>Array.from(X.u8(t),x=>x.toString(2).padStart(8,'0')).join('').replace(/./g,b=>(b==='1')===p.ieee?'01':'10'),dec:(t,p)=>{const g=X.chunk(t.replace(/[^01]/g,''),2);if(g.some(x=>x==='00'||x==='11'))throw Error('Встретилась пара 00 или 11, это не манчестерский код');return X.outb(X.chunk(g.map(x=>(x==='01')===p.ieee?'1':'0').join(''),8).map(x=>parseInt(x,2)))}});
C({id:'dtmf',n:'Частоты тонального набора',cat:'sign',d:'Пары частот вроде 697 1209 в кнопки телефона.',h:'Числа 697, 770, 852, 941 и 1209, 1336, 1477, 1633.',enc:t=>[...t.toUpperCase()].filter(c=>'123A456B789C*0#D'.includes(c)).map(c=>{const i='123A456B789C*0#D'.indexOf(c);return[697,770,852,941][i>>2]+'+'+[1209,1336,1477,1633][i&3]}).join(' '),dec:t=>{const n=X.nums(t),r=[];const L=[697,770,852,941],H=[1209,1336,1477,1633];const nr=(a,x)=>a.reduce((b,v,i)=>Math.abs(v-x)<Math.abs(a[b]-x)?i:b,0);for(let i=0;i+1<n.length;i+=2){const[a,b]=[n[i],n[i+1]].sort((x,y)=>x-y);r.push('123A456B789C*0#D'[nr(L,a)*4+nr(H,b)])}return r.join('')}});
const RC='чёрный коричневый красный оранжевый жёлтый зелёный синий фиолетовый серый белый'.split(' ');
C({id:'resist',n:'Цвета резисторов',cat:'sign',d:'Названия цветов в цифры от 0 (чёрный) до 9 (белый).',h:'Список из десяти основных цветов.',enc:t=>(t.match(/\d/g)||[]).map(d=>RC[d]).join(' '),dec:t=>{const R=[[/^(ч[её]рн|black)/i,0],[/^(корич|brown)/i,1],[/^(красн|red)/i,2],[/^(оранж|orange)/i,3],[/^(ж[её]лт|yellow)/i,4],[/^(зел|green)/i,5],[/^(син|blue)/i,6],[/^(фиол|violet|purple)/i,7],[/^(сер|gr[ae]y)/i,8],[/^(бел|white)/i,9]];return t.split(/[\s,;]+/).map(w=>(R.find(r=>r[0].test(w))||[0,''])[1]).join('')}});

// ---------- эзотерические языки ----------
X.bf=(src,inp='')=>{const c=src.replace(/[^+\-<>[\].,]/g,''),j={},s=[];for(let i=0;i<c.length;i++){if(c[i]==='[')s.push(i);if(c[i]===']'){const k=s.pop();if(k===undefined)throw Error('Лишняя скобка ]');j[i]=k;j[k]=i}}if(s.length)throw Error('Не закрыта скобка [');
  const m=new Uint8Array(60000),o=[];let p=0,k=0,n=0;const I=X.u8(inp);for(let i=0;i<c.length;i++){if(++n>3e7)throw Error('Программа работает слишком долго');switch(c[i]){case'+':m[p]++;break;case'-':m[p]--;break;case'>':p=(p+1)%60000;break;case'<':p=(p+59999)%60000;break;case'.':o.push(m[p]);if(o.length>1e5)return X.b2s(o);break;case',':m[p]=I[k++]||0;break;case'[':if(!m[p])i=j[i];break;case']':if(m[p])i=j[i]}}return X.b2s(o)};
const txt2bf=t=>{let o='',v=0;for(const b of X.u8(t)){const d=b-v;if(Math.abs(d)>12){const a=Math.floor(Math.sqrt(Math.abs(d))),q=Math.floor(Math.abs(d)/a),r=Math.abs(d)-a*q;o+='>'+'+'.repeat(a)+'[<'+(d>0?'+':'-').repeat(q)+'>-]<'+(d>0?'+':'-').repeat(r)}else o+=(d>0?'+':'-').repeat(Math.abs(d));o+='.';v=b}return o};
C({id:'bf',n:'Brainfuck',cat:'code',d:'Программа из восьми знаков. Выполняет её и показывает вывод.',h:'Только + − < > [ ] . ,',p:[{k:'inp',n:'Ввод программы',t:'text',v:''}],enc:txt2bf,dec:(t,p)=>X.bf(t,p.inp)});
const OK={'. ?':'>','? .':'<','. .':'+','! !':'-','! .':'.','. !':',','! ?':'[','? !':']'};
C({id:'ook',n:'Ook!',cat:'code',d:'Brainfuck на языке орангутана. Понимает и краткую запись без слова Ook.',h:'Повторяется Ook. Ook! Ook?',enc:t=>[...txt2bf(t)].map(c=>{const[a,b]=Object.keys(OK).find(k=>OK[k]===c).split(' ');return`Ook${a} Ook${b}`}).join(' '),dec:t=>X.bf(X.chunk(t.replace(/[^.!?]/g,''),2).map(p=>OK[p[0]+' '+p[1]]||'').join(''))});
X.wspace=s=>{s=s.replace(/[^ \t\n]/g,'');const pc0={};let i=0;const S=[],H={},CS=[];let o='',n=0;
  const num=()=>{const g=s[i++]==='\t'?-1:1;let v=0;while(s[i]!=='\n'){if(i>=s.length)throw Error('Обрыв программы');v=v*2+(s[i++]==='\t'?1:0)}i++;return g*v},lab=()=>{let l='';while(s[i]!=='\n'){if(i>=s.length)throw Error('Обрыв программы');l+=s[i++]}i++;return l};
  const ops=[];while(i<s.length){const st=i,a=s.substr(i,1);let op;const T=(x)=>s.startsWith(x,st);
    const O=[['  ','push',1],[' \n ','dup'],[' \n\t','swap'],[' \n\n','drop'],[' \t ','copy',1],[' \t\n','slide',1],['\t   ','add'],['\t  \t','sub'],['\t  \n','mul'],['\t \t ','div'],['\t \t\t','mod'],['\t\t ','store'],['\t\t\t','load'],['\n  ','lab',2],['\n \t','call',2],['\n \n','jmp',2],['\n\t ','jz',2],['\n\t\t','jn',2],['\n\t\n','ret'],['\n\n\n','end'],['\t\n  ','outc'],['\t\n \t','outn'],['\t\n\t ','inc'],['\t\n\t\t','inn']];
    op=O.find(x=>T(x[0]));if(!op)break;i+=op[0].length;const ar=op[2]===1?num():op[2]===2?lab():0;if(op[1]==='lab')pc0[ar]=ops.length;ops.push([op[1],ar])}
  if(!ops.length)throw Error('Нет программы Whitespace');
  for(let p=0;p<ops.length;p++){if(++n>5e6)throw Error('Программа работает слишком долго');const[k,a]=ops[p];const q=()=>S.pop()||0;let x,y;
    switch(k){case'push':S.push(a);break;case'dup':S.push(S[S.length-1]);break;case'swap':x=q();y=q();S.push(x,y);break;case'drop':q();break;case'copy':S.push(S[S.length-1-a]);break;case'slide':x=q();S.splice(-a,a);S.push(x);break;case'add':x=q();S.push(q()+x);break;case'sub':x=q();S.push(q()-x);break;case'mul':S.push(q()*q());break;case'div':x=q();S.push(Math.floor(q()/x));break;case'mod':x=q();S.push(mod(q(),x));break;case'store':x=q();H[q()]=x;break;case'load':S.push(H[q()]||0);break;case'call':CS.push(p);p=pc0[a];break;case'jmp':p=pc0[a];break;case'jz':if(q()===0)p=pc0[a];break;case'jn':if(q()<0)p=pc0[a];break;case'ret':p=CS.pop();break;case'end':return o;case'outc':o+=String.fromCodePoint(Math.max(0,q()));break;case'outn':o+=q();break}}return o};
C({id:'wspace',n:'Whitespace',cat:'code',d:'Программа из пробелов, табуляций и переводов строк.',h:'Файл или текст выглядит пустым, но не пуст.',enc:t=>[...t].map(c=>'   '+c.codePointAt(0).toString(2).replace(/0/g,' ').replace(/1/g,'\t')+'\n\t\n  ').join('')+'\n\n\n',dec:t=>X.wspace(t)});
C({id:'dead',n:'Deadfish',cat:'code',d:'Язык из четырёх команд: i, d, s, o.',h:'Только буквы i, d, s, o.',enc:t=>{let v=0,o='';for(const b of X.u8(t)){const d=b-v;o+=(d>0?'i':'d').repeat(Math.abs(d))+'o';v=b}return o},dec:t=>{let v=0;const r=[];for(const c of t.toLowerCase()){if(c==='i')v++;else if(c==='d')v--;else if(c==='s')v*=v;else if(c==='o')r.push(v);if(v===256||v<0)v=0}return r.every(x=>x>8&&x<256)?X.b2s(r):r.join(' ')}});
const MX1='+b(29e*j1VMEKLyC})8&m#~W>qxdRp0wkrUo[D7,XTcA"lI.v%{gJh4G\\-=O@5`_3i<?Z\';FNQuY]szf$!BS/|t:Pn6^Ha',MX2='5z]&gqtyfr$(we4{WP)H-Zn,[%\\3dL+Q;>U!pJS72FhOA1CB6v^=I_0/8|jsb9m<.TVac`uY*MK\'X~xDl}REokN:#?G"i@';
X.malb=s=>{const c=s.replace(/\s/g,''),m=new Int32Array(59049);if(c.length<2)throw Error('Слишком короткая программа');for(let i=0;i<c.length;i++){const x=c.charCodeAt(i);if(x<33||x>126||!'ji*p</vo'.includes(MX1[(x-33+i)%94]))throw Error('Это не программа Malbolge');m[i]=x}
  const op=(x,y)=>{const T=[[1,0,0],[1,0,2],[2,2,1]];let r=0,k=1;for(let i=0;i<10;i++){r+=T[y%3][x%3]*k;x=x/3|0;y=y/3|0;k*=3}return r};for(let i=c.length;i<59049;i++)m[i]=op(m[i-1],m[i-2]);
  let A=0,C=0,D=0,o='';for(let n=0;n<2e7;n++){const x=m[C];if(x<33||x>126)return o;switch(MX1[(x-33+C)%94]){case'j':D=m[D];break;case'i':C=m[D];break;case'*':A=m[D]=(m[D]/3|0)+m[D]%3*19683;break;case'p':A=m[D]=op(A,m[D]);break;case'<':o+=String.fromCharCode(A&255);break;case'v':return o}if(m[C]>32&&m[C]<127)m[C]=MX2.charCodeAt(m[C]-33);C=(C+1)%59049;D=(D+1)%59049}return o};
C({id:'malb',n:'Malbolge',cat:'code',d:'Самый неудобный язык программирования. Выполняет программу и показывает вывод.',h:'Нечитаемая смесь знаков, часто начинается с (= или D\'`.',dec:t=>X.malb(t)});

// ---------- текстовые трюки ----------
C({id:'rev',n:'Задом наперёд',cat:'text',d:'Переворачивает весь текст, порядок слов или буквы в каждом слове.',ex:'тевирп',p:[P.sel('m','Что переворачивать','all',[['all','Весь текст'],['words','Порядок слов'],['in','Буквы внутри слов'],['lines','Порядок строк']])],...(()=>{const f=(t,p)=>p.m==='all'?X.rev(t):p.m==='words'?t.split(/(\s+)/).reverse().join(''):p.m==='lines'?t.split('\n').reverse().join('\n'):t.replace(/[^\s]+/g,X.rev);return{enc:f,dec:f}})()});
C({id:'salt',n:'Солёный язык',cat:'text',d:'После каждой гласной вставлено «с» и та же гласная: присивесет = привет. Букву можно сменить.',h:'Слоги вида «аса», «осо», «исии».',ex:'присивесет',p:[P.key('с','Буква или слог')],enc:(t,p)=>t.replace(/[аеёиоуыэюяaeiouy]/gi,v=>v+p.key+v.toLowerCase()),dec:(t,p)=>t.replace(new RegExp('([аеёиоуыэюяaeiouy])'+p.key.replace(/[^\p{L}]/gu,'\\$&')+'\\1','gi'),'$1')});
const LI=['бвгджзклмн','щшчцхфтсрп'];
C({id:'litorea',n:'Тарабарская грамота (литорея)',cat:'sub',d:'Древнерусская тайнопись: согласные меняются парами б↔щ, в↔ш, г↔ч, д↔ц, ж↔х, з↔ф, к↔т, л↔с, м↔р, н↔п.',h:'Гласные на местах, а согласные дают нечитаемые слова.',ex:'нмишек',...(()=>{const f=t=>[...t].map(c=>{const l=c.toLowerCase();let i=LI[0].indexOf(l),r=l;if(i>=0)r=LI[1][i];else if((i=LI[1].indexOf(l))>=0)r=LI[0][i];return c===l?r:r.toUpperCase()}).join('');return{enc:f,dec:f}})()});
C({id:'pig',n:'Поросячья латынь (Pig Latin)',cat:'text',d:'Начальные согласные в конце слова и «ay»: ellohay = hello.',h:'Почти все слова кончаются на ay.',ex:'ellohay orldway',enc:t=>t.replace(/[a-z]+/gi,w=>/^[aeiou]/i.test(w)?w+'way':w.replace(/^([^aeiouy]*qu|[^aeiou][^aeiouy]*)(.*)$/i,'$2$1ay').toLowerCase()),
  dec:t=>{const L=X.lm('en');return t.replace(/[a-z]+/gi,w=>{const m=w.toLowerCase().match(/^(.+)ay$/);if(!m)return w;const b=m[1],c=[];if(b.endsWith('w'))c.push(b.slice(0,-1));for(let k=1;k<=Math.min(4,b.length-1);k++)c.push(b.slice(-k)+b.slice(0,-k));c.push(b);return c.map(x=>[L.lp.get(x)??-12,x]).sort((a,b)=>b[0]-a[0])[0][1]})}});
C({id:'leet',n:'Leet (1337)',cat:'text',d:'Цифры вместо похожих букв: h3ll0.',h:'Цифры внутри слов.',ex:'h3ll0 w0rld',enc:t=>swp(t,'aeiostAEIOST','431057431057'),dec:t=>t.replace(/\|\\\/\|/g,'m').replace(/\\\/\\\//g,'w').replace(/\|-\|/g,'h').replace(/\|\)/g,'d').replace(/\(\)/g,'o').replace(/\/\\/g,'a').replace(/\\\//g,'v').replace(/\|</g,'k').replace(/[4@]/g,'a').replace(/3/g,'e').replace(/1/g,(m,i,s)=>/[a-z]/i.test(s[i-1]||'')&&/[a-z013457]/i.test(s[i+1]||'')?'l':'i').replace(/0/g,'o').replace(/[5$]/g,'s').replace(/7|\+/g,'t').replace(/9/g,'g').replace(/8/g,'b').replace(/6/g,'g').replace(/2/g,'z').replace(/!/g,'i')});
const UD='ɐqɔpǝɟƃɥᴉɾʞlɯuodbɹsʇnʌʍxʎz',UN='abcdefghijklmnopqrstuvwxyz',UX={'ı':'i','ɓ':'g','ᵷ':'g','ן':'l','∀':'A','Ɔ':'C','Ǝ':'E','Ⅎ':'F','⅁':'G','פ':'G','⅂':'L','˥':'L','Ԁ':'P','ᴚ':'R','┴':'T','⊥':'T','∩':'U','Λ':'V','⅄':'Y','¿':'?','¡':'!','˙':'.','Ɩ':'1','ᄅ':'2','Ɛ':'3','ㄣ':'4','ϛ':'5','ㄥ':'7','ɯ':'m','ǝ':'e'};
C({id:'flip',n:'Перевёрнутый текст',cat:'text',d:'Буквы вверх ногами: ʇxǝʇ = text.',h:'Знаки ǝ ɐ ɥ ʇ ʎ.',ex:'ollǝɥ',enc:t=>X.rev([...t.toLowerCase()].map(c=>UN.includes(c)?[...UD][UN.indexOf(c)]:c).join('')),dec:t=>X.rev([...t].map(c=>{const i=[...UD].indexOf(c);return UX[c]||(i>=0?UN[i]:c)}).join(''))});
const SC='ᴀʙᴄᴅᴇꜰɢʜɪᴊᴋʟᴍɴᴏᴘǫʀꜱᴛᴜᴠᴡxʏᴢ';
C({id:'fancy',n:'Нормализация Юникода',cat:'text',d:'Превращает 𝓱𝓮𝓵𝓵𝓸, ⓗⓔⓛⓛⓞ, ｈｅｌｌｏ, 🄷🄴🄻🄻🄾, 🇭🇮 и z̸a̸l̸g̸o̸ в обычный текст.',h:'Красивые буквы из Юникода.',dec:t=>[...t.normalize('NFKC').normalize('NFD').replace(/[\u0300-\u0305\u0307\u0309-\u036f\u0489\u1ab0-\u1aff\u1dc0-\u1dff\u20d0-\u20ff]/g,'').normalize('NFC')].map(c=>{const x=c.codePointAt(0);for(const b of[0x1F130,0x1F150,0x1F170,0x1F1E6])if(x>=b&&x<b+26)return EN[x-b];const i=[...SC].indexOf(c);return i>=0?UN[i]:c}).join('')});
const HL='AaBCcEeHKkMOoPpTXxyu',HR='АаВСсЕеНКкМОоРрТХхуи'.replace('и','υ');
X.homog=t=>{const w=[];let o='';for(const m of t.matchAll(/[\p{L}]+/gu)){const s=m[0],r=(s.match(/[а-яё]/gi)||[]).length,e=(s.match(/[a-z]/gi)||[]).length;if(r&&e)for(const c of s)if(r>=e?/[a-z]/i.test(c):/[а-яё]/i.test(c)){w.push(c);o+=swp(c,HL,HR)}}return{found:w,text:o}};
const ZW=/[\u200b-\u200f\u2060-\u2064\ufeff\u00ad\u034f\u061c\u180e\u202a-\u202e]/g;X.ZW=ZW;
X.zerow=t=>{const out=[],z=t.match(ZW)||[];const tags=[...t].map(c=>c.codePointAt(0)).filter(c=>c>0xe0000&&c<0xe0080);if(tags.length)out.push(['Невидимые теги Юникода',String.fromCharCode(...tags.map(c=>c-0xe0000))]);
  const vs=[...t].map(c=>c.codePointAt(0)).filter(c=>c>=0xfe00&&c<=0xfe0f||c>=0xe0100&&c<=0xe01ef);if(vs.length>2)out.push(['Селекторы вариантов',X.outb(vs.map(c=>c<0xff00?c-0xfe00:c-0xe0100+16))]);
  if(z.length>3){const s=[...new Set(z)];const code=s.map(c=>'U+'+c.charCodeAt(0).toString(16).toUpperCase());const try2=(a,b,n)=>{const bits=z.filter(c=>c===a||c===b).map(c=>c===a?'0':'1').join('');for(const w of[8,7,16]){const t=X.chunk(bits,w).filter(x=>x.length===w).map(x=>parseInt(x,2));const q=w===16?String.fromCharCode(...t):X.b2s(t);if(q.length&&X.printable(q)>.85)out.push([`${n}, по ${w} бит`,q])}};
    for(let i=0;i<s.length;i++)for(let j=0;j<s.length;j++)if(i!==j&&s.length<6)try2(s[i],s[j],`${code[i]}=0, ${code[j]}=1`);
    // Марбах/330k: по 8 знаков в системе с основанием от числа видов
    const N=s.length;if(N>=3&&N<=5){const o=[...s].sort();const L=N===3?6:N===4?4:4;const pm=X.perms(o.join(''));for(const q of pm){const v=X.chunk(z,Math.ceil(Math.log(65536)/Math.log(N))).map(g=>g.reduce((a,c)=>a*N+q.indexOf(c),0));const st=v.every(x=>x>8&&x<65536)?String.fromCharCode(...v):'';if(st&&X.printable(st)>.95){out.push([`${N} вида знаков, основание ${N}`,st]);break}}}
    out.push(['Последовательность знаков',z.map(c=>s.indexOf(c)).join('')+'\n'+code.map((c,i)=>i+' = '+c).join(', ')])}
  return out};
X.perms=s=>{const r=[],f=(a,b)=>{if(!b.length)r.push(a);else for(let i=0;i<b.length;i++)f(a+b[i],b.slice(0,i)+b.slice(i+1))};f('',s);return r};
C({id:'zerow',n:'Невидимые знаки',cat:'text',d:'Ищет послание в знаках нулевой ширины, невидимых тегах и селекторах.',h:'Текст весит больше, чем кажется, курсор «застревает».',enc:t=>'\u2060'+Array.from(X.u8(t),x=>x.toString(2).padStart(8,'0')).join('').replace(/0/g,'\u200b').replace(/1/g,'\u200c'),dec:t=>{const r=X.zerow(t);if(!r.length)throw Error('Невидимых знаков нет');return r.length===1||X.rate(r[0][1]).ev>2?r[0][1]:r.map(x=>x[0]+':\n'+x[1]).join('\n\n')}});
C({id:'spaces',n:'Пробелы в конце строк (SNOW)',cat:'text',d:'Одинарный пробел = 0, двойной = 1, либо пробелы и табуляции в конце строк.',dec:t=>{const a=(t.match(/[ \t]+$/gm)||[]).join('');if(a.length>7){for(const[z,o]of[[' ','\t'],['\t',' ']]){const b=[...a].map(c=>c===z?'0':'1').join('');const s=X.outb(X.chunk(b,8).filter(x=>x.length===8).map(x=>parseInt(x,2)));if(X.printable(s)>.9)return s}}const b=(t.trim().match(/[ \u00a0]+/g)||[]).map(x=>x.length>1?'1':'0').join('');if(/1/.test(b)){for(const w of[8,7])for(const i of[0,1]){const s=X.outb(X.chunk(i?b.replace(/./g,c=>1-c):b,w).filter(x=>x.length===w).map(x=>parseInt(x,2)));if(s&&X.printable(s)>.9)return s}return'Биты: '+b}throw Error('Необычных пробелов не видно')}});
// Всё, что можно вычитать из обычного текста
X.hidden=t=>{const r=[],add=(n,s)=>{if(s&&s.length>1)r.push([n,s])};const W=t.match(/[\p{L}\p{N}’'-]+/gu)||[],LN=t.split(/\r?\n/).map(s=>s.trim()).filter(Boolean),SN=t.split(/[.!?…]+\s+/).map(s=>s.trim()).filter(Boolean),fl=s=>(s.match(/[\p{L}\p{N}]/u)||[''])[0],ll=s=>(s.match(/[\p{L}\p{N}](?=[^\p{L}\p{N}]*$)/u)||[''])[0];
  add('Первые буквы строк (акростих)',LN.map(fl).join(''));add('Последние буквы строк (телестих)',LN.map(ll).join(''));if(LN.length>2){add('Первые слова строк',LN.map(s=>s.split(/\s+/)[0]).join(' '));add('Последние слова строк',LN.map(s=>s.split(/\s+/).pop()).join(' '));add('Лесенка: буква номер строки',LN.map((s,i)=>[...s.replace(/[^\p{L}]/gu,'')][i]||'').join(''))}
  add('Первые буквы предложений',SN.length>2?SN.map(fl).join(''):'');add('Первые буквы слов',W.map(w=>w[0]).join(''));add('Вторые буквы слов',W.map(w=>w[1]||'').join(''));add('Последние буквы слов',W.map(w=>w[w.length-1]).join(''));
  const caps=(t.match(/\p{Lu}/gu)||[]).join(''),low=(t.match(/\p{Ll}/gu)||[]).join('');if(caps.length>1&&low.length>1){add('Только заглавные',caps);if(low.length<caps.length)add('Только строчные',low)}
  add('Только цифры',(t.match(/\d+/g)||[]).join(' '));add('Знаки препинания',(t.match(/[^\p{L}\p{N}\s]/gu)||[]).join(''));add('Длины слов',W.length>2?W.map(w=>w.length).join(' '):'');add('Текст в скобках',(t.match(/[([{][^)\]}]+[)\]}]/g)||[]).join(' '));
  const A=[...t.replace(/[^\p{L}\p{N}]/gu,'')];for(let n=2;n<=9;n++)for(let k=0;k<n;k++)if(A.length>=n*3)add(`Каждая ${n}-я буква, начиная с ${k+1}-й`,A.filter((_,i)=>i%n===k).join(''));
  const hg=X.homog(t);if(hg.found.length)add('Буквы чужого алфавита в словах',hg.found.join('')+' → '+hg.text);
  return r};

// ---------- время и координаты ----------
C({id:'time',n:'Время Unix',cat:'num',d:'Секунды или миллисекунды с 1970 года в дату и обратно.',h:'Число из 10 или 13 цифр.',ex:'1325635200',enc:t=>{const d=Date.parse(t);if(isNaN(d))throw Error('Не понимаю дату. Пример: 2012-01-04 12:00');return String(d/1000|0)},dec:t=>{const n=X.nums(t);if(!n.length)throw Error('Нет числа');return n.map(v=>{const d=new Date(v>1e11?v:v*1000);return isNaN(d)?'?':d.toISOString().replace('T',' ').replace('.000Z',' UTC')}).join('\n')}});
const GH='0123456789bcdefghjkmnpqrstuvwxyz',OL='23456789CFGHJMPQRVWX';
X.geo=t=>{const r=[];const push=(n,a,o)=>{if(Math.abs(a)<=90&&Math.abs(o)<=180)r.push({n,lat:a,lon:o})};let m;
  if(m=t.match(/(-?\d{1,3}[.,]\d{2,})\s*°?\s*([NSсю])?[\s,;/]+(-?\d{1,3}[.,]\d{2,})\s*°?\s*([EWвз])?/i)){let a=+m[1].replace(',','.'),o=+m[3].replace(',','.');if(/[sю]/i.test(m[2]||''))a=-a;if(/[wз]/i.test(m[4]||''))o=-o;push('Десятичные градусы',a,o)}
  const D=[...t.matchAll(/(\d{1,3})\s*[°º:\s]\s*(\d{1,2}(?:[.,]\d+)?)\s*['′’:\s]?\s*(?:(\d{1,2}(?:[.,]\d+)?)\s*["″”]?|''|)\s*(с\.?\s?ш|ю\.?\s?ш|в\.?\s?д|з\.?\s?д|[NSEW])/gi)];if(D.length>=2){const v=D.slice(0,2).map(x=>{const f=s=>+String(s||0).replace(',','.');let q=f(x[1])+f(x[2])/60+f(x[3])/3600;return[/^(s|w|ю|з)/i.test(x[4])?-q:q,/^(e|w|в|з)/i.test(x[4])]});const la=v.find(x=>!x[1]),lo=v.find(x=>x[1]);if(la&&lo)push('Градусы, минуты, секунды',la[0],lo[0])}
  const s=t.trim();if(/^[23456789CFGHJMPQRVWX]{4,8}\+[23456789CFGHJMPQRVWX]{0,7}$/i.test(s)&&s.indexOf('+')===8){const c=s.toUpperCase().replace('+','').replace(/0/g,'');let a=-90,o=-180,p=20;for(let i=0;i<Math.min(10,c.length);i+=2){a+=OL.indexOf(c[i])*p;o+=OL.indexOf(c[i+1])*p;p/=20}p*=20;let pa=p,po=p;for(let i=10;i<c.length;i++){pa/=5;po/=4;const v=OL.indexOf(c[i]);a+=(v/4|0)*pa;o+=v%4*po}push('Plus code',a+pa/2,o+po/2)}
  if(/^[a-r]{2}\d\d([a-x]{2}(\d\d)?)?$/i.test(s)){const u=s.toUpperCase();let o=(u.charCodeAt(0)-65)*20-180+ +u[2]*2,a=(u.charCodeAt(1)-65)*10-90+ +u[3];if(u.length>4){o+=(u.charCodeAt(4)-65)/12+1/24;a+=(u.charCodeAt(5)-65)/24+1/48}else{o+=1;a+=.5}push('Локатор Мейденхеда',a,o)}
  else if(/^[0-9b-hjkmnp-z]{5,12}$/i.test(s)&&/\d/.test(s)&&/[a-z]/i.test(s)){let e=1,A=[-90,90],O=[-180,180];for(const c of s.toLowerCase()){const v=GH.indexOf(c);for(let b=4;b>=0;b--){const R=e?O:A,q=(R[0]+R[1])/2;if(v>>b&1)R[0]=q;else R[1]=q;e^=1}}push('Geohash',(A[0]+A[1])/2,(O[0]+O[1])/2)}
  return r};
C({id:'geo',n:'Координаты',cat:'num',d:'Градусы и минуты, Geohash, Plus code, локатор Мейденхеда в точку на карте.',h:'Два числа до 90 и до 180, знаки ° и ′.',ex:'55°45′07″ с.ш. 37°36′56″ в.д.',dec:t=>{const g=X.geo(t);if(!g.length)throw Error('Не нашёл координат');return g.map(x=>`${x.n}: ${x.lat.toFixed(6)}, ${x.lon.toFixed(6)}\nhttps://www.openstreetmap.org/?mlat=${x.lat.toFixed(6)}&mlon=${x.lon.toFixed(6)}#map=15/${x.lat.toFixed(5)}/${x.lon.toFixed(5)}`).join('\n\n')},
  enc:t=>{const g=X.geo(t)[0];if(!g)throw Error('Введите координаты');const d=(v,p,m)=>{const a=Math.abs(v),q=Math.floor(a),w=Math.floor((a-q)*60),e=((a-q)*60-w)*60;return`${q}°${w}′${e.toFixed(2)}″${v<0?m:p}`};let e=1,A=[-90,90],O=[-180,180],h='';for(let i=0;i<9;i++){let v=0;for(let b=0;b<5;b++){const R=e?O:A,x=e?g.lon:g.lat,q=(R[0]+R[1])/2;v*=2;if(x>=q){v++;R[0]=q}else R[1]=q;e^=1}h+=GH[v]}return`${d(g.lat,'N','S')} ${d(g.lon,'E','W')}\nGeohash: ${h}`}});
};
(globalThis.__ENG=globalThis.__ENG||[]).push(F);F(globalThis.X=globalThis.X||{});
})();
