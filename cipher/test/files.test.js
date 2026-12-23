// Файлы, стеганография, звук. node test/files.test.js
// Картинки и звук собираются здесь же; в test/data лежат файлы, сделанные настоящими outguess, steghide и zip
'use strict';
const fs=require('fs'),path=require('path'),zlib=require('zlib'),root=path.join(__dirname,'..');
for(const f of['lang','core','codes','ciphers','solve','files','stego','audio'])require('../js/'+f+'.js');
globalThis.CryptoJS=require('../vendor/crypto-js.js');
const X=globalThis.X,rd=f=>new Uint8Array(fs.readFileSync(path.join(__dirname,'data',f)));let ok=0,bad=0;
const ck=(n,v,s)=>{if(v)ok++;else{bad++;console.log('НЕТ',n,s===undefined?'':JSON.stringify(s)?.slice(0,200))}},tr=(n,f)=>{try{f()}catch(e){ck(n+': '+e.message,false)}};
const MSG='WELCOME. Good luck. 3301. Find the page.';
let sd=7;const rnd=n=>{sd=(sd*1103515245+12345)&0x7fffffff;return Math.floor(sd/0x80000000*n)};

// ---- картинки ----
const W=64,H=48,rgb=new Uint8Array(W*H*3).map((_,i)=>(i*7+rnd(9))&255);
const bits=[...X.s2b(MSG+'\0')].flatMap(b=>[7,6,5,4,3,2,1,0].map(k=>b>>k&1)),hid=rgb.map((v,i)=>i<bits.length?v&254|bits[i]:v);
const be=n=>[n>>>24,n>>>16&255,n>>>8&255,n&255],chunk=(t,d)=>{const b=[...Buffer.from(t),...d];return[...be(d.length),...b,...be(X.crc32(new Uint8Array(b)))]};
const png=(px,filt,extra=[],tail=[])=>{const raw=[];for(let y=0;y<H;y++){const f=filt<0?y%5:filt;raw.push(f);for(let x=0;x<W*3;x++){const v=px[y*W*3+x],a=x>2?px[y*W*3+x-3]:0,b=y?px[(y-1)*W*3+x]:0,c=x>2&&y?px[(y-1)*W*3+x-3]:0,p=a+b-c,pa=Math.abs(p-a),pb=Math.abs(p-b),pc=Math.abs(p-c);
  raw.push(v-[0,a,b,(a+b)>>1,pa<=pb&&pa<=pc?a:pb<=pc?b:c][f]&255)}}
  return new Uint8Array([137,80,78,71,13,10,26,10,...chunk('IHDR',[...be(W),...be(H),8,2,0,0,0]),...extra,...chunk('IDAT',zlib.deflateSync(Buffer.from(raw))),...chunk('IEND',[]),...tail])};
const same=(p,px)=>{for(let i=0;i<W*H;i++)for(let c=0;c<3;c++)if(p.data[i*4+c]!==px[i*3+c])return false;return p.w===W&&p.h===H};
for(let f=0;f<5;f++)tr('png '+f,()=>ck('PNG, фильтр '+f,same(X.png(png(rgb,f)),rgb)));
tr('png mix',()=>ck('PNG, все фильтры',same(X.png(png(hid,-1)),hid)));
{const row=W*3+3&~3,d=new Uint8Array(row*H);for(let y=0;y<H;y++)for(let x=0;x<W;x++)for(let c=0;c<3;c++)d[(H-1-y)*row+x*3+c]=hid[(y*W+x)*3+2-c];
  const h=Buffer.alloc(54);h.write('BM');h.writeUInt32LE(54+d.length,2);h.writeUInt32LE(54,10);h.writeUInt32LE(40,14);h.writeInt32LE(W,18);h.writeInt32LE(H,22);h.writeUInt16LE(1,26);h.writeUInt16LE(24,28);
  tr('bmp',()=>ck('BMP',same(X.bmp(new Uint8Array([...h,...d])),hid)))}
tr('lsb',()=>{const r=X.lsbScan(X.png(png(hid,4)));ck('текст в младших битах',r[0]?.t.includes(MSG),r[0]);ck('в чистой картинке ничего',X.lsbScan(X.png(png(rgb,4))).length===0)});
tr('хвост',()=>{const zip=rd('p.zip'),r=X.inspect(png(rgb,0,chunk('tEXt',[...Buffer.from('Comment\0look at 3301')]),zip),'t.png');ck('PNG распознан',/PNG/.test(r.type),r.type);ck('подпись в PNG',JSON.stringify(r).includes('look at 3301'));ck('архив после конца картинки',r.files.some(f=>/zip/i.test(f.type+f.n)),r.files.map(f=>f.n))});
tr('zip',()=>ck('пароль ZIP',JSON.stringify(X.zipCrack(rd('p.zip'),['one','two','cat','rabbit','x'])).includes('rabbit')));

// ---- outguess и steghide ----
tr('outguess',()=>ck('outguess 0.2',X.utf8(X.outguess(X.ogBits(rd('og_q420.jpg'))))===MSG));
tr('steghide',()=>{const o=X.steghide(rd('sh_q420.jpg'),'cicada');ck('steghide',o&&o.ok&&X.utf8(o.d)===MSG);ck('steghide, чужой пароль',!X.steghide(rd('sh_q420.jpg'),'wrong')?.ok)});

// ---- звук ----
const R=8000,tone=(o,f,ms,a=.6)=>{o.push([f,ms,a])},wav=(seq,rate=R)=>{let n=0;for(const[,ms]of seq)n+=ms;const N=Math.ceil(n*rate/1e3),b=Buffer.alloc(44+N*2);b.write('RIFF');b.writeUInt32LE(36+N*2,4);b.write('WAVEfmt ',8);b.writeUInt32LE(16,16);b.writeUInt16LE(1,20);b.writeUInt16LE(1,22);b.writeUInt32LE(rate,24);b.writeUInt32LE(rate*2,28);b.writeUInt16LE(2,32);b.writeUInt16LE(16,34);b.write('data',36);b.writeUInt32LE(N*2,40);
  let ph=0,i=0,t=0;for(const[f,ms,a]of seq){t+=ms*rate/1e3;for(;i<t&&i<N;i++){let v=0;if(Array.isArray(f))for(const g of f)v+=Math.sin(2*Math.PI*g*i/rate)/f.length;else{ph+=2*Math.PI*f/rate;v=Math.sin(ph)}b.writeInt16LE(Math.round(32e3*(a*v+(rnd(200)-100)/5e3)),44+i*2)}}return new Uint8Array(b)};
tr('морзе',()=>{const o=[];tone(o,700,200,0);for(const c of X.run('morse','FIND THE PAGE 3301',{lang:'en'},'enc'))if(c==='.')tone(o,700,60),tone(o,700,60,0);else if(c==='-')tone(o,700,180),tone(o,700,60,0);else tone(o,700,c==='/'?60:120,0);tone(o,700,300,0);
  const w=X.wavPcm(wav(o)),m=X.audioMorse(w.pcm,w.rate);ck('Морзе в звуке',/FIND\s+THE\s+PAGE\s+3301/.test(X.run('morse',m.code)),X.run('morse',m.code));ck('скорость Морзе',Math.abs(m.wpm-20)<3,m.wpm)});
tr('dtmf',()=>{const lo=[697,770,852,941],hi=[1209,1336,1477,1633],K='123A456B789C*0#D',o=[[0,100,0]],s='3301*845145127#';for(const c of s){const i=K.indexOf(c);o.push([[lo[i>>2],hi[i&3]],90,.8],[0,70,0])}const w=X.wavPcm(wav(o));ck('тональный набор',X.audioDtmf(w.pcm,w.rate).replace(/\s/g,'')===s,X.audioDtmf(w.pcm,w.rate));ck('запись из sox',X.audioDtmf(...(z=>[z.pcm,z.rate])(X.wavPcm(rd('d1.wav')))).length>3)});
tr('sstv',()=>{const o=[[1900,300,.8],[1200,10,.8],[1900,300,.8],[1200,30,.8]],id=44,px=(x,y,c)=>c===0?x*255/319:c===1?y:(x>>5)+(y>>5)&1?220:40;let p=0;for(let i=0;i<7;i++){const b=id>>i&1;p^=b;o.push([b?1100:1300,30,.8])}o.push([p?1100:1300,30,.8],[1200,30,.8]);
  for(let y=0;y<256;y++){o.push([1200,4.862,.8],[1500,.572,.8]);for(const c of[1,2,0]){for(let x=0;x<320;x++)o.push([1500+800*px(x,y,c)/255,146.432/320,.8]);o.push([1500,.572,.8])}}o.push([1500,200,.1]);
  const w=X.wavPcm(wav(o,11025)),r=X.sstv(w.pcm,w.rate);let e=0;for(let y=0;y<256;y++)for(let x=0;x<320;x++)for(let c=0;c<3;c++)e+=Math.abs(r.data[(y*320+x)*4+c]-px(x,y,c));e/=256*320*3;ck('SSTV Martin M1',r.name==='Martin M1'&&r.w===320&&e<14,[r.name,r.w,r.h,e])});
console.log(`файлы и звук: верно ${ok}, ошибок ${bad}`);process.exitCode=bad?1:0;
