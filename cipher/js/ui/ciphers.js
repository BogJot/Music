// Вкладка «Шифры»: любой из шифров вручную, с параметрами, в обе стороны
{
const CAT=[['sign','Азбуки и знаки'],['code','Кодировки'],['num','Числа'],['text','Игры с текстом'],['sub','Замена'],['poly','Ключ-слово (многоалфавитные)'],['grid','Таблицы и квадраты'],['perm','Перестановки'],['key','Книжные'],['mach','Машины и механизмы'],['mod','Побитовые и веб'],['rune','Руны и редкие азбуки']];
const SAMPLE='THE KEY IS HIDDEN BEHIND THE THIRD DOOR';
let api;
const GM=[['Морзе','morse'],['двоич','bin'],['Брайль','braille'],['руны','gem'],['Brainfuck','bf'],['JWT','jwt'],['числа','a1z26'],['hex','hex'],['ADFGVX','adfgvx'],['Base32','b32'],['Base64','b64'],['Ascii85','b85']];
U.open=(id,p)=>{U.show('ciphers');api.pick(id,p);U.jump()};
// Поля параметров шифра; get() отдаёт значения
U.form=(ps,vals,on)=>{const v={},box=h('.row'),rows=[];for(const d of ps)v[d.k]=vals&&vals[d.k]!==undefined?vals[d.k]:d.v;
  const upd=()=>{for(const[d,e]of rows)e.hidden=!!(d.if&&!d.if(v));on()};
  for(const d of ps){let e;const set=x=>{v[d.k]=x;upd()};
    if(d.t==='sel')e=U.f(d.n,U.sel(d.o.map(o=>Array.isArray(o)?o:[o,o]),v[d.k],x=>set(d.o.some(o=>(Array.isArray(o)?o[0]:o)===x)?x:d.o.map(o=>Array.isArray(o)?o[0]:o).find(o=>String(o)===x))));
    else if(d.t==='bool')e=U.chk(d.n,v[d.k],set);
    else if(d.t==='num'){const i=h('input',{type:'number',min:d.min,max:d.max,value:v[d.k]??'',inputmode:'numeric'});i.oninput=()=>{if(i.value!==''&&!Number.isNaN(+i.value))set(+i.value)};e=U.f(d.n,i);v[d.k]!==undefined&&(i.value=v[d.k])}
    else if(d.t==='area'){const i=h('textarea.a',{rows:4,placeholder:d.ph,value:v[d.k]??''});i.oninput=()=>set(i.value);e=U.f(d.n,i,'.wide')}
    else{const i=h('input',{type:'text',placeholder:d.ph,value:v[d.k]??'',autocapitalize:'off',spellcheck:'false'});i.oninput=()=>set(i.value);e=U.f(d.n,i,'.grow')}
    rows.push([d,e]);box.append(e)}
  for(const[d,e]of rows)e.hidden=!!(d.if&&!d.if(v));return{box,v}};
U.tab('ciphers','Шифры',root=>{
let cur=X.by[U.store.get('cipher','')||GM.find(([k])=>U.guess(U.text).includes(k))?.[1]||'caesar']||X.reg[0],mode='dec',form,saved={};
const q=h('input',{type:'search',id:'cq',placeholder:`Поиск среди ${X.reg.length} шифров`}),list=h('.list'),items=h('div'),box=h('div'),out=h('div'),br=h('div');
const pick=h('select',{id:'cpick',onchange:()=>show(pick.value)});
for(const[c,n]of CAT){const g=h('optgroup',{label:n});for(const e of X.reg)if(e.cat===c)g.append(h('option',{value:e.id},e.n));pick.append(g)}
const fill=()=>{const s=q.value.trim().toLowerCase();const r=[];for(const[c,n]of CAT){const L=X.reg.filter(e=>e.cat===c&&(!s||(e.n+' '+e.id+' '+(e.d||'')+' '+(e.h||'')).toLowerCase().includes(s)));if(L.length)r.push(h('h3',null,n),L.map(e=>h('button',{'data-id':e.id,'aria-current':e===cur?'true':undefined,onclick:()=>show(e.id)},e.n)))}items.replaceChildren(...(r.length?r.flat():[h('p',null,'Такого шифра нет. Попробуйте другое слово.')]))};
q.oninput=fill;
const src=()=>{const t=U.text;if(t)return[t,false];if(mode==='enc')return[SAMPLE,true];if(cur.ex)return[cur.ex,true];try{return[cur.enc(SAMPLE,form.v),true]}catch{return['',true]}};
const calc=()=>{const[t,ex]=src();br.replaceChildren();br.job?.stop?.();if(!t){out.replaceChildren(U.msg('Вставьте текст в поле наверху.'));return}
  try{const f=mode==='enc'?cur.enc:cur.dec,r=String(f(t,form.v));out.replaceChildren(...[ex&&U.msg('Поле наверху пустое, поэтому показан пример: ',h('span.mono',null,t.slice(0,300))),U.out(r,{step:cur.n+(mode==='enc'?' (шифрование)':''),top:1})].filter(Boolean))}
  catch(e){out.replaceChildren(U.err(e.message||'Этот текст так не читается'))}};
const deb=U.deb(calc,120);
const brute=()=>{const[t]=src();U.run(br,tick=>U.job('brute',[cur.id,t,form.v],tick),r=>{br.replaceChildren(h('h3',null,'Все варианты, лучшие сверху'),...r.slice(0,40).map(x=>{const o=U.out(x.t,{step:cur.n+' '+x.l,meta:[h('b',null,x.l),x.s>3&&U.sure(x.s)]});return o}))})};
const show=(id,p)=>{if(form&&cur)saved[cur.id]=form.v;cur=X.by[id];U.store.set('cipher',id);pick.value=id;if(p)mode='dec';if(!cur.enc)mode='dec';
  form=U.form(cur.p||[],p||saved[id],()=>{deb()});
  box.replaceChildren(...U.head(cur.n,cur.d),cur.h?h('p',null,h('b',null,'Как узнать: '),cur.h):'',cur.enc?U.seg([['dec','Расшифровать'],['enc','Зашифровать']],mode,v=>{mode=v;calc()},'Направление'):'',form.box,cur.brute?h('.row',null,h('button.b.p',{onclick:brute},'Перебрать все варианты')):'');
  for(const b of items.querySelectorAll('button'))b.dataset.id===id?b.setAttribute('aria-current','true'):b.removeAttribute('aria-current');calc()};
root.append(h('.two',null,(list.append(h('label.vh',{for:'cq'},'Поиск шифра'),q,items),list),h('div',null,h('.pick',null,U.f('Шифр',pick)),box,out,br)));
fill();show(cur.id);api={pick:(id,p)=>{show(id,p);items.querySelector('[aria-current]')?.scrollIntoView({block:'nearest'})}};
return{input:calc}});
}
