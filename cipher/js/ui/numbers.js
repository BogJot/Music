// Вкладка «Числа»: свойства числа, ряды, магические квадраты, системы счисления, координаты, даты, счёт
{
const nf=n=>n.toLocaleString('ru'),pr=n=>{n=Number(n);return n>1&&n<1e12&&X.isP(n)};
// ---- калькулятор на целых числах любой длины: + − × / % ^ ! скобки и функции
const FN={gcd:(a,b)=>{a=a<0n?-a:a;b=b<0n?-b:b;while(b)[a,b]=[b,a%b];return a},lcm:(a,b)=>a&&b?a*b/FN.gcd(a,b):0n,inv:(a,m)=>{const r=X.binv(((a%m)+m)%m,m);if(r===null)throw Error('Обратного числа нет: у чисел есть общий делитель.');return r},powmod:(a,b,m)=>{if(b<0n||m<1n)throw Error('Степень и модуль должны быть положительными.');return X.pow(((a%m)+m)%m,b,m)},
  sqrt:a=>{if(a<0n)throw Error('Корень из отрицательного числа не берётся.');return X.bsqrt(a)},rev:a=>{const s=String(a<0n?-a:a);return BigInt([...s].reverse().join(''))},sum:(...a)=>a.reduce((x,y)=>x+y,0n),xor:(a,b)=>a^b,and:(a,b)=>a&b,or:(a,b)=>a|b,
  prime:n=>{if(n<1n||n>200000n)throw Error('Номер простого числа: от 1 до 200 000.');return BigInt(X.primes(Number(n)).at(-1))},digits:a=>[...String(a<0n?-a:a)].reduce((x,y)=>x+BigInt(y),0n)};
U.calc=s=>{const T=s.toLowerCase().replace(/[×·]/g,'*').replace(/[÷:]/g,'/').replace(/−/g,'-').replace(/\bmod\b/g,'%').replace(/\*\*/g,'^').match(/0x[0-9a-f]+|0b[01]+|\d[\d_ \u00a0]*|[a-z]+|\S/g)||[];let i=0;
  const eat=c=>{if(T[i]!==c)throw Error(T[i]===undefined?`Не хватает «${c}».`:`Не ожидался знак «${T[i]}».`);i++};
  const big=a=>{if(String(a).length>20000)throw Error('Число слишком длинное.');return a};
  const atom=()=>{const t=T[i++];if(t===undefined)throw Error('Выражение не закончено.');if(/^\d/.test(t))return BigInt(t.replace(/[_ \u00a0]/g,''));if(t==='('){const v=add();eat(')');return v}if(/^[a-z]+$/.test(t)){if(!Object.hasOwn(FN,t))throw Error(`Неизвестная функция «${t}».`);eat('(');const a=[add()];while(T[i]===','||T[i]===';'){i++;a.push(add())}eat(')');if(FN[t].length>a.length)throw Error(`Функции «${t}» нужно чисел: ${FN[t].length}.`);return FN[t](...a)}throw Error(`Не ожидался знак «${t}».`)};
  const post=()=>{let v=atom();while(T[i]==='!'){i++;if(v<0n||v>3000n)throw Error('Факториал считается до 3000.');let r=1n;for(let k=2n;k<=v;k++)r*=k;v=r}return v};
  const pw=()=>{const a=post();if(T[i]==='^'){i++;const b=un();if(b<0n)throw Error('Отрицательная степень даёт дробь.');if(b>1n&&a!==0n&&a!==1n&&a!==-1n&&BigInt(a.toString(2).length)*b>66000n)throw Error('Число слишком длинное. Для степени по модулю есть powmod(a, b, m).');return a**b}return a};
  const un=()=>{if(T[i]==='-'){i++;return-un()}if(T[i]==='+'){i++;return un()}return pw()};
  const mul=()=>{let a=un();while('*/%'.includes(T[i]||'?')){const o=T[i++],b=un();if(o==='*')a=big(a*b);else{if(!b)throw Error('На ноль делить нельзя.');if(o==='/'){if(a%b)U.calc.frac=true;a=a/b}else a=((a%b)+(b<0n?-b:b))%b}}return a};
  const add=()=>{let a=mul();while(T[i]==='+'||T[i]==='-'){const o=T[i++],b=mul();a=o==='+'?a+b:a-b}return a};
  U.calc.frac=false;const v=add();if(i<T.length)throw Error(`Не ожидался знак «${T[i]}».`);return v};

// ---- ряд чисел: на что похож и что дальше
const KNOWN=()=>{const P=X.primes(400);return[['Простые числа',P],['Простые минус 1 (функция Эйлера от простых)',P.map(x=>x-1)],['Функция Эйлера φ(n)',Array.from({length:300},(_,i)=>{let n=i+1,r=n;for(let p=2,m=n;p<=m;p++)if(m%p===0){r-=r/p;while(m%p===0)m/=p}return r})],
  ['Числа Фибоначчи',X.series('fib',60).map(Number)],['Числа Люка',(()=>{const r=[2,1];while(r.length<50)r.push(r.at(-1)+r.at(-2));return r})()],['Квадраты',Array.from({length:300},(_,i)=>i*i)],['Кубы',Array.from({length:200},(_,i)=>i**3)],['Треугольные числа',X.series('tri',300).map(Number)],['Степени двойки',Array.from({length:50},(_,i)=>2**i)],['Факториалы',(()=>{const r=[1];for(let i=1;i<19;i++)r.push(r.at(-1)*i);return r})()],
  ['Цифры числа π',X.series('pi',300).map(Number)],['Цифры числа e',X.series('e',300).map(Number)],['Числа Каталана',[1,1,2,5,14,42,132,429,1430,4862,16796,58786,208012,742900]],['Количество делителей',Array.from({length:300},(_,i)=>{let c=0;for(let k=1;k<=i+1;k++)if((i+1)%k===0)c++;return c})],['Составные числа',Array.from({length:600},(_,i)=>i+4).filter(x=>!pr(x))],['Эмирпы',[13,17,31,37,71,73,79,97,107,113,149,157,167,179,199,311,337,347,359,389,701,709,733,739,743,751,761,769,907,937,941,953,967,971,983,991,1009,1021,1031,1033]],['Взгляни и скажи',[1,11,21,1211,111221,312211,13112221,1113213211]],['Длина кодов Морзе для букв A–Z',[2,4,4,3,1,4,3,4,2,4,3,4,2,2,3,4,4,3,3,1,3,4,3,4,4,4]]]};
let known;
U.series=a=>{const r=[],n=a.length;known||=KNOWN();if(n<3)return r;
  for(const[k,v]of known){const m=v.indexOf(a[0]);for(let s=m;s>=0&&s+n<=v.length;s=v.indexOf(a[0],s+1)){let i=0;while(i<n&&v[s+i]===a[i])i++;if(i===n&&(n>3||!/Цифры|делителей|Длина/.test(k))){r.push([k+(s?`, начиная с ${s+1}-го`:''),v.slice(s+n,s+n+5)]);break}}}
  const d=a.slice(1).map((x,i)=>x-a[i]);if(d.every(x=>x===d[0]))r.push([`Каждое следующее на ${d[0]} больше`,[1,2,3].map(k=>a[n-1]+d[0]*k)]);
  else{if(a.every(x=>x)&&n>3&&a.slice(1).every((x,i)=>x/a[i]===a[1]/a[0]))r.push([`Каждое следующее в ${+(a[1]/a[0]).toFixed(4)} раза больше`,[1,2,3].map(k=>a[n-1]*(a[1]/a[0])**k)]);
    if(n>4&&a.slice(2).every((x,i)=>x===a[i]+a[i+1]))r.push(['Сумма двух предыдущих',(()=>{const b=a.slice();for(let i=0;i<4;i++)b.push(b.at(-1)+b.at(-2));return b.slice(n)})()]);
    let T=[a],ok=0;while(T.at(-1).length>2){const q=T.at(-1),e=q.slice(1).map((x,i)=>x-q[i]);T.push(e);if(e.every(x=>x===e[0])&&e.length>1){ok=1;break}}if(ok&&T.length<n-1&&T.length<6){const b=T.map(x=>x.at(-1)),o=[];for(let k=0;k<3;k++){for(let i=b.length-2;i>=0;i--)b[i]+=b[i+1];o.push(b[0])}r.push([`Многочлен степени ${T.length-1}`,o])}
    if(n>5)for(const s of[2,3]){const Q=Array.from({length:s},(_,k)=>a.filter((_,i)=>i%s===k));if(Q.every(q=>q.length>2&&q.slice(1).every((x,i)=>x-q[i]===q[1]-q[0]))){r.push([`${s} ряда вперемежку: `+Q.map(q=>q.join(', ')).join(' и '),[]]);break}}}
  return r};
const letters=a=>{const r=[],L='ABCDEFGHIJKLMNOPQRSTUVWXYZ',R='АБВГДЕЁЖЗИЙКЛМНОПРСТУФХЦЧШЩЪЫЬЭЮЯ',P=X.GEM.p,m=(x,n)=>((x%n)+n)%n,add=(l,f)=>{const s=a.map(f);if(s.every(x=>x!==undefined&&x!==null))r.push([l,s.join('')])};
  add('A = 1',x=>L[x-1]);add('A = 0',x=>L[x]);add('А = 1, русский алфавит',x=>R[x-1]);if(a.some(x=>x>26||x<0))add('По модулю 26, A = 0',x=>L[m(x,26)]);add('Коды символов',x=>x>31&&x<1114112&&(x<0xd800||x>0xdfff)?String.fromCodePoint(x):undefined);add('Простые числа рун',x=>P.includes(x)?X.GEM.l[P.indexOf(x)]:undefined);add('Номера рун с нуля',x=>X.GEM.l[x]);
  const P2=X.primes(26);add('Номер простого числа: 2 = A, 3 = B',x=>P2.includes(x)?L[P2.indexOf(x)]:undefined);return r};

U.tab('numbers','Числа',root=>{
const box=h('div');let part,api={};
const num=()=>{const i=h('input.mono',{type:'text',id:'numIn',inputmode:'text',spellcheck:'false',value:U.store.get('num','3301')}),out=h('div',{'aria-live':'polite'});
  const go=()=>{const s=i.value.trim();if(!s)return out.replaceChildren();let n;try{n=X.pnum(s);if(n===null)n=U.calc(s)}catch{return out.replaceChildren(U.err('Введите целое число, например 3301, 0xCE5 или 2^61-1.'))}if(n<0n)n=-n;U.store.set('num',s.slice(0,2000));
    U.run(out,tick=>U.job('factor',[String(n),{ms:15000}],tick),r=>out.replaceChildren(h('.scroll',null,U.kv(r))))};
  i.oninput=U.deb(go,400);api.input=t=>{const s=t.trim();if(/^(0x[0-9a-f]+|\d{2,})$/i.test(s)&&s!==i.value)i.value=s;go()};
  return[h('p',null,'Простое ли число, на что делится, что даёт задом наперёд и как выглядит в других системах. Для Цикады это обычный тайник: 3301 и 1033 простые в обе стороны.'),U.f('Число',i,'.wide'),out]};

const seq=()=>{const ta=h('textarea.a',{id:'seqIn',rows:2,spellcheck:'false'}),out=h('div');ta.value=U.store.get('seq','2, 3, 5, 7, 11, 13');
  const go=()=>{U.store.set('seq',ta.value.slice(0,5000));const a=X.nums(ta.value).map(Number).filter(Number.isFinite);if(a.length<2)return out.replaceChildren(U.msg('Введите несколько чисел через пробел или запятую.'));
    const r=U.series(a),L=letters(a),d=a.slice(1).map((x,i)=>x-a[i]),k=[h('h3',null,'Что это за ряд')];
    k.push(r.length?h('.scroll',null,h('table',null,h('tbody',null,r.map(([n,v])=>h('tr',null,h('td',null,n),h('td.mono',null,v.length?'дальше '+v.map(x=>Number.isInteger(x)?String(x):String(+x.toFixed(4))).join(', '):'')))))):U.msg(a.length<3?'Для угадывания ряда нужно хотя бы три числа.':'Известного ряда не видно. Посмотрите на разности и буквы ниже.'));
    if(L.length)k.push(h('h3',null,'Числа буквами'),h('.scroll',null,h('table',null,h('tbody',null,L.map(([n,s])=>h('tr',null,h('td.k',null,n),h('td.mono',null,s.slice(0,400)),h('td',null,h('button.lnk',{onclick:()=>U.set(s,n)},'На вход'))))))));
    const s=a.reduce((x,y)=>x+y,0),D=letters(d.map(Math.abs)).slice(0,2);k.push(h('h3',null,'Подсчёты'),h('.scroll',null,U.kv([['Чисел',String(a.length)],['Сумма',nf(s)+(pr(s)?', простое число':'')],['Наименьшее и наибольшее',nf(Math.min(...a))+' и '+nf(Math.max(...a))],['Разности соседних',d.slice(0,200).join(', ')],...D.map(([n,v])=>['Разности буквами, '+n,v.slice(0,200)]),['Простых среди них',String(a.filter(x=>pr(x)).length)]])));out.replaceChildren(...k)};
  ta.oninput=U.deb(go,150);
  const n=h('input',{type:'number',id:'serN',min:1,max:5000,value:30}),kind=U.sel([['prime','Простые'],['tot','Простые минус 1'],['fib','Фибоначчи'],['sq','Квадраты'],['tri','Треугольные'],['pi','Цифры π'],['e','Цифры e'],['nat','Натуральные']],'prime',()=>mk(),'serK'),mo=h('input',{type:'number',id:'serM',min:0,max:1000000,value:0}),ser=h('div');
  const mk=()=>{const c=Math.max(1,Math.min(5000,+n.value||30)),m=BigInt(Math.max(0,Math.floor(+mo.value||0)));const v=X.series(kind.value,c).map(x=>{x=BigInt(x);return String(m?x%m:x)});ser.replaceChildren(U.out(v.join(' '),{step:'Ряд'}))};
  n.oninput=mo.oninput=U.deb(mk,150);
  api.input=t=>{const a=X.nums(t);if(/^[\d\s,;.\-]+$/.test(t.trim())&&a.length>2)ta.value=t.trim();go()};mk();
  return[U.f('Ряд чисел',ta,'.wide'),out,h('h3',null,'Готовые ряды'),h('.row',null,U.f('Ряд',kind),U.f('Сколько чисел',n),U.f('Остаток от деления на',mo)),ser]};

const PRE=[['Сумма 1033, Liber Primus','272 138 341 131 151\n366 199 130 320 18\n226 245 91 245 226\n18 320 130 199 366\n151 131 341 138 272'],['Сумма 3301, Liber Primus','434 1311 312 278 966\n204 812 934 280 1071\n626 620 809 620 626\n1071 280 934 812 204\n966 278 312 1311 434'],['Ло Шу, 3 × 3','2 7 6\n9 5 1\n4 3 8'],['Дюрер, «Меланхолия»','16 3 2 13\n5 10 11 8\n9 6 7 12\n4 15 14 1']];
const sq=()=>{const ta=h('textarea.a',{id:'sqIn',rows:5,spellcheck:'false'}),out=h('div'),ord=h('input',{type:'number',id:'sqN',min:3,max:20,value:5});ta.value=U.store.get('sq',PRE[0][1]);
  const parse=()=>{const L=ta.value.split('\n').map(l=>X.nums(l).map(Number)).filter(l=>l.length);if(L.length===1){const n=Math.sqrt(L[0].length);if(Number.isInteger(n)&&n>1)return Array.from({length:n},(_,i)=>L[0].slice(i*n,i*n+n))}return L};
  const go=()=>{U.store.set('sq',ta.value.slice(0,5000));const g=parse(),c=g.length?X.magicCheck(g):null;if(!c)return out.replaceChildren(U.msg('Нужна квадратная таблица: одинаковое число строк и столбцов.'));
    const all=[...c.R,...c.C,c.d1,c.d2],q=v=>all.filter(x=>x===v).length,M=[...all].sort((a,b)=>q(b)-q(a))[0],bad=v=>v===M?'':'.err',S=pr(M),cell=(t,v)=>h(t+'.mono'+bad(v),null,String(v));
    out.replaceChildren(U.msg(c.ok?h('b',null,`Магический: все строки, столбцы и диагонали дают ${nf(M)}. `):h('b',null,'Не магический: суммы разные. '),c.ok&&S?`${M} это простое число${M===1033||M===3301?', подпись Цикады':''}.`:c.ok?'':'Неверные суммы выделены красным: возможно, там вписано не то число или спрятана подсказка.'),
      h('.scroll',null,h('table',null,h('tbody',null,g.map((r,i)=>h('tr',null,r.map(x=>h('td.mono',null,String(x))),cell('th',c.R[i]))),h('tr',null,c.C.map(x=>cell('th',x)),h('th.mono',null,'Σ'))))),U.kv([['Диагонали',`${c.d1} и ${c.d2}`],['Простых чисел в таблице',String(g.flat().filter(x=>pr(x)).length)],['Все числа',nf(g.flat().reduce((a,b)=>a+b,0))]]),
      h('.row',null,h('button.b',{onclick:()=>U.open('msq',{m:ta.value})},'Читать текст по этому квадрату'),h('button.b',{onclick:()=>{ta.value=g[0].map((_,i)=>g.map(r=>r[i]).join(' ')).join('\n');go()}},'Поменять строки и столбцы')))};
  ta.oninput=U.deb(go,150);const mk=()=>{ta.value=X.magic(Math.max(3,Math.min(20,+ord.value||5))).map(r=>r.join(' ')).join('\n');go()};
  api.input=t=>{const L=t.trim().split('\n').map(l=>X.nums(l).length);if(L.length>2&&L.every(x=>x===L.length)&&/^[\d\s,;.|]+$/.test(t))ta.value=t.trim();go()};
  return[h('p',null,'В таблице с одинаковыми суммами может лежать порядок чтения букв, сдвиги или сумма-подсказка.'),h('.row',null,PRE.map(([n,v])=>h('button.b',{onclick:()=>{ta.value=v;go()}},n))),U.f('Таблица, строка за строкой',ta,'.wide'),out,h('.row',null,U.f('Составить квадрат со стороной',ord),h('button.b',{onclick:mk},'Составить'))]};

const base=()=>{const i=h('input.mono',{type:'text',id:'baseIn',spellcheck:'false',autocapitalize:'off',value:U.store.get('base','3301')}),out=h('div');const DG='0123456789abcdefghijklmnopqrstuvwxyz';
  const go=()=>{const s=i.value.trim().toLowerCase().replace(/\s/g,'').replace(/^(0x(?=[0-9a-f]+$)|0b(?=[01]+$)|0o(?=[0-7]+$))/,'');U.store.set('base',s.slice(0,500));if(!/^[0-9a-z]+$/.test(s)||s.length>300)return out.replaceChildren(U.msg('Введите цифры и латинские буквы без знаков, не длиннее 300.'));
    const mn=Math.max(2,...[...s].map(c=>DG.indexOf(c)+1)),val=b=>{let n=0n;for(const c of s)n=n*BigInt(b)+BigInt(DG.indexOf(c));return n},dec=/^\d+$/.test(s)?BigInt(s):null,txt=n=>X.numText(n).slice(0,2).map(x=>x[1]).join(' · ').slice(0,80),row=(a,...v)=>h('tr',null,h('td.k',null,a),v.map(x=>h('td.mono',null,x)));
    const T=(cap,cols,rows)=>[h('h3',null,cap),h('.scroll',null,h('table',null,h('thead',null,h('tr',null,cols.map(x=>h('th',null,x)))),h('tbody',null,rows)))];
    out.replaceChildren(...T('Если это запись в другой системе',['Основание','Значит','Текстом'],Array.from({length:37-mn},(_,k)=>k+mn).filter(b=>b>=2).map(b=>{const n=val(b);return row(String(b),String(n),txt(n))})),...(dec!==null?T('Это же число в других системах',['Основание','Запись'],Array.from({length:35},(_,k)=>row(String(k+2),dec.toString(k+2)))):[]))};
  i.oninput=U.deb(go,200);api.input=t=>{const s=t.trim();if(/^[0-9a-z]{2,300}$/i.test(s)&&/\d/.test(s))i.value=s;go()};
  return[h('p',null,'Когда основание неизвестно, видно сразу все варианты.'),U.f('Запись числа',i,'.wide'),out]};

const geo=()=>{const i=h('input',{type:'text',id:'geoIn',value:U.store.get('geo',''),placeholder:'52.2167 21.0333 или 52°13′00″N 21°02′00″E'}),out=h('div');
  const dms=(v,p,n)=>{const a=Math.abs(v),s=Math.round(a*36000)/10;return`${Math.floor(s/3600)}°${String(Math.floor(s%3600/60)).padStart(2,'0')}′${(s%60).toFixed(1).padStart(4,'0')}″${v<0?n:p}`};
  const go=()=>{const s=i.value.trim();U.store.set('geo',s.slice(0,300));if(!s)return out.replaceChildren(U.msg('Подходят десятичные градусы, градусы с минутами, Geohash (u4pruydqqvj), Plus code (9G4FCMX4+VC) и локатор радиолюбителей (KO85).'));
    const r=X.geo(s);if(!r.length)return out.replaceChildren(U.msg('Координаты не распознаны. Если перед вами только цифры, попробуйте поставить точку после первых двух: 522167 210333 это 52.2167 21.0333.'));
    out.replaceChildren(...r.map(p=>{const a=p.lat.toFixed(6),o=p.lon.toFixed(6);return h('div',null,h('h3',null,p.n),U.kv([['Десятичные',`${a}, ${o}`],['Градусы',`${dms(p.lat,'N','S')} ${dms(p.lon,'E','W')}`],['Противоположная точка',`${(-p.lat).toFixed(5)}, ${(p.lon>0?p.lon-180:p.lon+180).toFixed(5)}`]]),h('.row',null,h('a',{href:`https://www.openstreetmap.org/?mlat=${a}&mlon=${o}#map=16/${a}/${o}`,target:'_blank',rel:'noopener noreferrer'},'Карта OpenStreetMap'),h('a',{href:`https://www.google.com/maps?q=${a},${o}`,target:'_blank',rel:'noopener noreferrer'},'Карты Google'),h('a',{href:`https://yandex.ru/maps/?pt=${o},${a}&z=16&l=map`,target:'_blank',rel:'noopener noreferrer'},'Яндекс Карты')))}))};
  i.oninput=U.deb(go,200);api.input=t=>{if(t.length<200&&X.geo(t).length)i.value=t.trim();go()};
  return[h('p',null,'Цикада вывешивала плакаты с QR-кодами в разных городах, а места давала координатами.'),U.f('Координаты',i,'.wide'),out]};

const date=()=>{const pad=(n,k=2)=>String(n).padStart(k,'0'),iso=d=>`${d.getFullYear()}-${pad(d.getMonth()+1)}-${pad(d.getDate())}`,now=new Date();
  const a=h('input.d',{type:'date',id:'dateA',value:iso(now)}),b=h('input.d',{type:'date',id:'dateB',value:'2012-01-04'}),u=h('input.mono',{type:'text',id:'dateU',value:''}),add=h('input',{type:'number',id:'dateN',value:0}),out=h('div'),o2=h('div');
  const D=s=>{const m=s.match(/^(\d{4,6})-(\d\d)-(\d\d)$/);return m?new Date(Date.UTC(+m[1],m[2]-1,+m[3])):null},f=d=>d.toLocaleDateString('ru',{weekday:'long',day:'numeric',month:'long',year:'numeric',timeZone:'UTC'}),day=864e5;
  const go=()=>{const x=D(a.value),y=D(b.value);if(!x)return out.replaceChildren(U.msg('Выберите дату.'));const j=x/day+2440587.5,n0=Date.UTC(x.getUTCFullYear(),0,1),dn=(x-n0)/day+1,age=(((j-2451550.26)%29.530588853)+29.530588853)%29.530588853,s=a.value.replace(/-/g,'');
    const R=[['День недели',f(x)],['Номер дня в году',String(dn)],['Unix-время в полночь UTC',String(x/1000)],['Юлианский день',String(j+.5)],['Луна',age<1.5||age>28?'новолуние':age<6.5?'растущий серп':age<8.5?'первая четверть':age<13.5?'растущая':age<16?'полнолуние':age<21?'убывающая':age<23.5?'последняя четверть':'убывающий серп'],['Числом',s+(pr(s)?', простое':'')],['День и месяц подряд',s.slice(6)+s.slice(4,6)+' и '+s.slice(4,6)+s.slice(6)]];
    if(y){const k=Math.round((y-x)/day);R.push(['До второй даты',(k<0?'минус ':'')+U.plural(Math.abs(k),'день','дня','дней')])}if(+add.value)R.push([`Плюс ${add.value} дн.`,f(new Date(+x+Math.round(+add.value)*day))]);out.replaceChildren(h('.scroll',null,U.kv(R)))};
  const uu=()=>{const s=u.value.trim();if(!s)return o2.replaceChildren();const r=[];const q=(l,ms)=>{const d=new Date(ms);if(!isNaN(d)&&Math.abs(d.getUTCFullYear())<9999)r.push([l,d.toISOString().replace('T',' ').replace(/\.000Z|Z/,'')+' UTC'])};if(/^-?\d+(\.\d+)?$/.test(s)){const n=+s;q('Unix, секунды',n*1000);q('Unix, миллисекунды',n);q('Excel, дни с 1900 года',(n-25569)*day);q('Apple, секунды с 2001 года',(n+978307200)*1000);q('Windows FILETIME',n/1e4-11644473600000);q('Юлианский день',(n-2440587.5)*day);if(s.length===8)q('ГГГГММДД',Date.UTC(+s.slice(0,4),s.slice(4,6)-1,+s.slice(6)))}
    o2.replaceChildren(r.length?h('.scroll',null,U.kv(r)):U.msg('Введите число.'))};
  a.oninput=b.oninput=add.oninput=go;u.oninput=uu;api.input=t=>{const s=t.trim();if(/^\d{8,18}$/.test(s)){u.value=s;uu()}};go();
  return[h('.row',null,U.f('Дата',a),U.f('Вторая дата',b),U.f('Прибавить дней',add)),out,h('h3',null,'Число, похожее на время'),U.f('Число',u,'.wide'),o2]};

const calc=()=>{const i=h('input.mono',{type:'text',id:'calcIn',spellcheck:'false',autocapitalize:'off',value:U.store.get('calc','3301 * 1033 mod 29')}),out=h('div');
  const go=()=>{const s=i.value;U.store.set('calc',s.slice(0,2000));if(!s.trim())return out.replaceChildren();try{const v=U.calc(s),t=v>=0n&&String(v).length<2000?X.numText(v).slice(0,4):[];out.replaceChildren(U.out(String(v),{top:1,step:'Счёт',notes:U.calc.frac?['Деление с остатком: дробная часть отброшена.']:[]}),...(t.length?[U.kv(t)]:[]))}catch(e){out.replaceChildren(U.err(e.message))}};
  i.oninput=U.deb(go,150);api.input=()=>go();
  return[h('p',null,'Считает целые числа любой длины. Знаки: + − * / ^ ! mod и скобки.'),U.f('Выражение',i,'.wide'),out,h('details',null,h('summary',null,'Функции'),U.kv([['powmod(a, b, m)','a в степени b по модулю m'],['inv(a, m)','обратное к a по модулю m'],['gcd(a, b), lcm(a, b)','общий делитель и общее кратное'],['sqrt(a)','целый корень'],['prime(n)','простое число с номером n'],['rev(a)','число задом наперёд'],['digits(a)','сумма цифр'],['xor(a, b), and(a, b), or(a, b)','действия с битами']]))]};

const P={num,seq,sq,base,geo,date,calc};
const show=v=>{part=P[v]?v:'num';U.store.set('nt',part);seg.set(part);api={};box.replaceChildren(...P[part]());api.input?.(U.text)};
const seg=U.seg([['num','О числе'],['seq','Ряды'],['sq','Магические квадраты'],['base','Системы счисления'],['geo','Координаты'],['date','Даты'],['calc','Калькулятор']],'num',v=>show(v),'Раздел');
root.append(...U.head('Числа','Простые числа, ряды, квадраты, координаты и даты.'),seg,box);show(U.store.get('nt','num'));
U.numTab=show;
return{input:t=>api.input?.(t)}});
}
