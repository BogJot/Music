// Каркас страницы: общий ввод, цепочка шагов, вкладки, фоновые задания, показ результатов
const U={steps:[{l:'Исходный текст',t:''}],at:0,tabs:[],cur:null,file:null};
const $=s=>document.querySelector(s);
// Элемент из описания; строки всегда попадают в страницу как текст
const h=(tag,p,...kids)=>{const[t,...cl]=tag.split('.'),e=document.createElement(t||'div');if(cl.length)e.className=cl.join(' ');
  for(const k in p||{}){const v=p[k];if(v===undefined||v===null)continue;if(k.startsWith('on'))e.addEventListener(k.slice(2),v);else if(k==='value'||k==='checked'||k==='disabled'||k==='hidden'||k==='open')e[k]=v;else e.setAttribute(k,v)}
  if(t==='button'&&!e.hasAttribute('type'))e.type='button';e.append(...kids.flat(9).filter(x=>x!==null&&x!==undefined&&x!==false));return e};
const svg=s=>{const t=document.createElement('template');t.innerHTML=s;return t.content.firstChild}; // только для своих рисунков
U.store={get(k,d){try{const v=localStorage.getItem('decoder3301.'+k);return v===null?d:JSON.parse(v)}catch{return d}},set(k,v){try{localStorage.setItem('decoder3301.'+k,JSON.stringify(v))}catch{}}};
let toastT;U.toast=s=>{const t=$('#toast');t.textContent=s;t.classList.add('on');clearTimeout(toastT);toastT=setTimeout(()=>t.classList.remove('on'),2200)};
U.plural=(n,a,b,c)=>{const d=n%10,e=n%100;return n.toLocaleString('ru')+' '+(d===1&&e!==11?a:d>1&&d<5&&(e<11||e>14)?b:c)};
U.copy=async s=>{try{await navigator.clipboard.writeText(s);U.toast('Скопировано')}catch{const a=h('textarea',{value:s,style:'position:fixed;opacity:0'});document.body.append(a);a.select();const ok=document.execCommand('copy');a.remove();U.toast(ok?'Скопировано':'Браузер не дал скопировать: выделите текст вручную')}};

// ---- скачивание: в артефакте через его разрешение, в обычном браузере ссылкой
let dl=null;U.framed=!!window.claude?.use;
if(U.framed)window.claude.use('downloads').then(d=>dl=d).catch(()=>{});
U.save=async(name,data)=>{const b=data instanceof Blob?data:new Blob([data]);
  if(dl){try{await dl.save({filename:name,data:b})}catch{U.toast('Файл не сохранён')}return}
  if(U.framed){U.toast('Здесь скачивание недоступно');return}
  const u=URL.createObjectURL(b),a=h('a',{href:u,download:name});document.body.append(a);a.click();a.remove();setTimeout(()=>URL.revokeObjectURL(u),5000)};

// ---- фоновые потоки
const SRC=()=>'self.X={};'+__ENG.map(f=>`(${f})(self.X);`).join('\n')+
`;onmessage=async e=>{const{f,a,seed}=e.data;let last=0;const tick=(l,p)=>{const n=Date.now();if(n-last>90){last=n;postMessage({l,p})}};try{if(seed!==undefined)X.seed(seed);postMessage({r:await X.W[f](...a,tick)})}catch(x){postMessage({e:x&&x.message||String(x)})}};`;
// Потоки с дополнительной библиотекой (lib) живут отдельно: исходник берётся из функции __LIB_<имя>
const urls={},pool={};
const spawn=(lib='')=>new Worker(urls[lib]||=URL.createObjectURL(new Blob([lib&&`self.__LIB_${lib}=${globalThis['__LIB_'+lib]};\n`,SRC()],{type:'text/javascript'})));
U.warm=()=>{try{const idle=pool['']||=[];if(!idle.length)idle.push(spawn())}catch{}};
U.job=(f,a,tick,seed,lib='')=>{let w,stop,end;const idle=pool[lib]||=[];const p=new Promise((ok,no)=>{
  const local=()=>setTimeout(async()=>{try{if(seed!==undefined)X.seed(seed);ok(await X.W[f](...a,()=>{}))}catch(x){no(x)}},30);
  try{w=idle.pop()||spawn(lib)}catch{return local()}
  stop=()=>{if(end)return;end=1;w.terminate();no(Object.assign(Error('Остановлено'),{stop:true}))};
  w.onmessage=e=>{const d=e.data;if('r'in d||'e'in d)end=1;if('r'in d){if(idle.length<2)idle.push(w);else w.terminate();ok(d.r)}else if('e'in d){if(idle.length<2)idle.push(w);else w.terminate();no(Error(d.e))}else tick&&tick(d.l,d.p)};
  w.onerror=e=>{end=1;w.terminate();no(Error(e.message||'Фоновый поток остановился'))};
  w.postMessage({f,a,seed})});p.stop=()=>stop&&stop();return p};
// Полоса хода и кнопка «Стоп». run(box, n=>обещание) сама убирает прошлый запуск в той же области
U.run=async(box,make,done)=>{box.job?.stop?.();const bar=h('i',{'aria-hidden':'true'}),lab=h('span',null,'Считаю…'),stop=h('button.b',{onclick:()=>j.stop?.()},'Стоп');const p=h('.prog',null,lab,bar,stop);box.replaceChildren(p);
  const tick=(l,v)=>{if(l)lab.textContent=l;if(v!==undefined)bar.style.setProperty('--v',Math.max(.02,Math.min(1,v)))};
  let j;try{j=make(tick);box.job=j;const r=await j;if(box.job!==j)return;box.replaceChildren();await done(r)}catch(e){if(box.job!==j)return;box.replaceChildren(U.err(e.stop?'Остановлено. Можно запустить снова.':e.message))}};
// Один и тот же поиск с разных случайных начал, лучшие ответы вместе
U.multi=(f,a,n,tick)=>{const k=Math.max(1,Math.min(n,(navigator.hardwareConcurrency||4)-1,6)),v=Array(k).fill(0),js=[];for(let i=0;i<k;i++)js.push(U.job(f,a,(l,p)=>{v[i]=p||0;tick(l,Math.min(...v))},11+i*7919));
  const p=Promise.all(js).then(r=>{const m=new Map();for(const x of r.flat()){const o=m.get(x.t);if(!o||x.s>o.s)m.set(x.t,x)}return[...m.values()].sort((a,b)=>b.s-a.s).slice(0,12)});p.stop=()=>js.forEach(j=>j.stop());return p};

// ---- показ
U.err=s=>h('p.err',{role:'alert'},s);
U.msg=(...k)=>h('.msg',null,...k);
const LIM=30000;
U.out=(t,o={})=>{const s=o.sp||t,cut=s.length>LIM;return h('.out'+(o.top?'.top1':''),null,o.meta&&h('.m',null,o.meta),h('.t',{lang:o.lang||'und'},cut?s.slice(0,LIM):s||'(пусто)'),cut&&h('p.n',null,`Показаны первые ${LIM.toLocaleString('ru')} знаков из ${s.length.toLocaleString('ru')}. Кнопки берут текст целиком.`),
  (o.notes||[]).map(x=>h('p.n',null,x)),
  h('.k',null,h('button.lnk',{onclick:()=>U.set(t,o.step||'Шаг'),'data-act':'in'},'На вход'),h('button.lnk',{onclick:()=>U.copy(s)},'Копировать'),h('button.lnk',{onclick:()=>U.note(s,o.step)},'В блокнот'),o.more))};
U.sure=s=>s>6?h('span.hi',null,'уверенно'):s>3?h('b',null,'похоже на текст'):h('span',null,'слабая догадка');
// Список ответов взломщика
U.hits=(r,o={})=>{if(!r||!r.length)return[U.msg(o.none||'Ничего осмысленного не нашлось. Попробуйте другой метод, подсказки или больше текста.')];return r.map((x,i)=>U.out(x.t,{sp:x.sp,top:i===0&&x.s>3,step:x.l,meta:[U.sure(x.s??x.ev),h('b',null,x.l||'')],more:x.id&&X.by[x.id]&&h('button.lnk',{onclick:()=>U.open(x.id,x.p)},'Открыть шифр')}))};
U.kv=rows=>h('table',null,h('tbody',null,rows.map(([k,v])=>h('tr',null,h('td.k',null,k),h('td.mono',null,v)))));
U.f=(n,el,cl='')=>{el.id||=`f${U.n=(U.n||0)+1}`;return h('.f'+cl,null,h('label',{for:el.id},n),el)};
U.chk=(n,v,on,id)=>{const c=h('input',{type:'checkbox',checked:!!v,id,onchange:()=>on&&on(c.checked)});const l=h('label.chk',null,c,n);l.box=c;return l};
U.sel=(opts,v,on,id)=>{const s=h('select',{id,onchange:()=>on&&on(s.value)},opts.map(([a,b])=>h('option',{value:a},b)));s.value=v;return s};
U.seg=(items,v,on,label)=>{const w=h('.seg',{role:'group','aria-label':label});const set=x=>{for(const b of w.children)b.setAttribute('aria-pressed',b.dataset.v===x)};for(const[a,b]of items)w.append(h('button',{'data-v':a,onclick:()=>{set(a);on(a)}},b));set(v);w.set=set;return w};
U.head=(t,p)=>[h('h2',null,t),p&&h('p.lead',null,p)];
U.deb=(f,ms)=>{let t;return(...a)=>{clearTimeout(t);t=setTimeout(()=>f(...a),ms)}};
// Библиотеки лежат в vendor/. Если страница открыта без этой папки, те же версии берутся с jsDelivr
const NPM='https://cdn.jsdelivr.net/npm/',tag=(src,integrity)=>new Promise((ok,no)=>document.head.append(h('script',{src,integrity,crossorigin:integrity&&'anonymous',onload:ok,onerror:()=>no(Error('Не загрузилась библиотека '+src.split('/').pop()+'. Проверьте интернет и попробуйте ещё раз.'))})));
const LIB={'vendor/crypto-js.js':['CryptoJS',['crypto-js@4.2.0/crypto-js.js','sha384-57VRFGvLpSky5EqUImBJSOkJI+6xYMONZqn8Zh70E+1DyMPpN1vQkaJaN4YqRmln']],
  'vendor/openpgp.min.js':['openpgp',['openpgp@6.3.3/dist/openpgp.min.js','sha384-jKDuyUFRJ2AxmzMjqWxr0OAs3+6BqnZdQLftfRT1KEXtBjeUgg1rX8rI0bvd/z9f']],
  'vendor/qr.js':['__LIB_qr',['jsqr@1.4.0/dist/jsQR.js','sha384-b5Ya4Bq3qCyz39m2ISh+4DxjAIljdeFwK/BsXLuj9gugaNwAcj/ia15fxNZL9Nlx'],['@zxing/library@0.21.3/umd/index.min.js','sha384-BzBxP10ZE72aitqj5UMmUsbKFliP/DZqA8Wq+BNNhlIJDGoEd1tpkMYXOg9+n6sB']]};
const has=n=>!!globalThis[n];
const cdn=src=>Promise.all(LIB[src].slice(1).map(([u,x])=>tag(NPM+u,x)));
U.scripts={};U.need=src=>U.scripts[src]||=(async()=>{const n=LIB[src][0];if(has(n))return;await tag(src).catch(()=>{});if(has(n))return;
  // распознавание кодов идёт в фоновом потоке, он загружает библиотеки сам
  if(n==='__LIB_qr')globalThis.__LIB_qr=function(){importScripts('https://cdn.jsdelivr.net/npm/jsqr@1.4.0/dist/jsQR.js','https://cdn.jsdelivr.net/npm/@zxing/library@0.21.3/umd/index.min.js')};
  else await cdn(src)})().catch(e=>{delete U.scripts[src];throw e});
U.cdn=cdn;

// ---- ввод и шаги
const inp=()=>$('#in');
Object.defineProperty(U,'text',{get:()=>U.steps[U.at].t});
U.set=(t,l)=>{U.steps=U.steps.slice(0,U.at+1);if(U.steps[U.at].t===''&&U.at===0)U.steps[0]={l:l||'Исходный текст',t};else if(t!==U.text){U.steps.push({l:l||'Шаг',t});U.at++}show();U.toast('Текст на входе');$('#top').scrollIntoView({block:'nearest'})};
U.goto=i=>{U.at=i;show()};
const show=()=>{inp().value=U.text;draw();U.changed()};
const draw=()=>{const s=$('#steps');s.replaceChildren(...(U.steps.length>1?U.steps.map((x,i)=>h('button',{onclick:()=>U.goto(i),'aria-current':i===U.at?'step':undefined,title:x.t.slice(0,200)},x.l)):[]));$('#bUndo').disabled=U.at===0;$('#bClear').disabled=!U.text;live()};
const live=()=>{const t=U.text;if(!t){$('#live').textContent='Пусто';return}const c=[...t],u=new Set(c.filter(x=>x.trim()));const a=[U.plural(c.length,'знак','знака','знаков'),U.plural(u.size,'разный','разных','разных')];const g=U.guess(t);if(g)a.push(g);$('#live').textContent=a.join(', ')};
U.guess=t=>{const s=t.trim(),n=s.replace(/\s/g,'');if(!s)return'';const T=[[/^[.\-·•—–_/|\s]+$/,'похоже на Морзе'],[/^[01\s]+$/,'двоичный код?'],[/^[\u2800-\u28ff\s]+$/,'это Брайль'],[/^[\u16a0-\u16ff\s\p{P}]+$/u,'это руны'],[/^[><+\-.,[\]\s]{8,}$/,'похоже на Brainfuck'],[/^-----BEGIN PGP/,'это блок PGP'],[/^U2FsdGVk/,'это OpenSSL Salted'],[/^eyJ/,'похоже на JWT'],[/^[\d\s,.;:\-/]+$/,'только числа'],[/^([0-9a-f]{2}[\s:]*){4,}$/i,'похоже на hex'],[/^[ADFGVX\s]{10,}$/,'похоже на ADFGVX'],[/^[A-Z2-7\s]{8,}={1,6}$/,'похоже на Base32'],[/^(?=.*[A-Z])(?=.*[a-z])(?=.*[\d+/=])[\w+/\s]{12,}={0,2}$/,n.length%4===0?'похоже на Base64':''],[/^<~|~>$/,'похоже на Ascii85']];for(const[r,l]of T)if(r.test(s))return l;return''};
U.changed=()=>{for(const t of U.tabs)t.dirty=true;poke()};
const poke=()=>{const t=U.cur;if(t&&t.root&&t.dirty){t.dirty=false;try{t.api.input?.(U.text)}catch(e){console.error(e)}}};

// ---- вкладки
U.tab=(id,n,build)=>U.tabs.push({id,n,build});
U.show=(id,quiet)=>{const t=U.tabs.find(x=>x.id===id)||U.tabs[0];if(!t.root){t.root=h('section',{id:'p-'+t.id,'aria-label':t.n});$('#main').append(t.root);t.api=t.build(t.root)||{};t.dirty=true}
  for(const x of U.tabs)if(x.root)x.root.hidden=x!==t;U.cur=t;for(const a of $('#tabs').children)a.dataset.v===t.id?a.setAttribute('aria-current','page'):a.removeAttribute('aria-current');
  const a=$(`#tabs a[data-v="${t.id}"]`);if(a){const n=$('#tabs');n.scrollLeft=a.offsetLeft-n.clientWidth/2+a.offsetWidth/2}
  if(!quiet&&location.hash!=='#'+t.id)try{history.replaceState(null,'','#'+t.id)}catch{}poke();t.api.show?.()};
U.jump=()=>{const y=$('#tabs').offsetTop;if(scrollY>y)scrollTo(0,y)};
