// Вкладка «Анализ»: частоты, индекс совпадений, период, скрытое в тексте
U.tab('analysis','Анализ',root=>{const box=h('div');root.append(...U.head('Анализ текста','Цифры, по которым узнают тип шифра.'),box);
const pct=x=>(x*100).toFixed(1).replace('.',',')+' %',num=(x,d=3)=>x.toFixed(d).replace('.',',');
const bars=(a,cls)=>{const m=Math.max(...a.map(x=>x[1]),1e-9);return h('.scroll',null,h('.bars',{style:`min-width:${Math.min(a.length*18,900)}px`},a.map(([k,v,r,tip])=>h('div',{title:tip||`${k}: ${v}`},h('i'+(r?'.r':''),{style:`height:${(v/m*100).toFixed(1)}%`}),h('span',null,k)))))};
const grams=(s,n)=>{const m=new Map();for(let i=0;i+n<=s.length;i++){const g=s.slice(i,i+n).join('');m.set(g,(m.get(g)||0)+1)}return[...m].sort((a,b)=>b[1]-a[1]).filter(x=>x[1]>1).slice(0,14)};
return{input:t=>{if(!t.trim())return box.replaceChildren(U.msg('Вставьте текст в поле наверху.'));
  t=t.slice(0,200000);const ch=[...t],rune=/[\u16a0-\u16ea]{3}/.test(t),up=t.toUpperCase().replace(/Ё/g,'Е'),L=[...up].filter(c=>rune?X.GEM.r.includes(c):/\p{L}/u.test(c)),ru=L.filter(c=>/[А-Я]/.test(c)).length>L.length/2,A=rune?X.GEM.r:ru?[...X.RU32]:[...X.EN];
  const cnt={};for(const c of L)cnt[c]=(cnt[c]||0)+1;const ix=L.map(c=>A.indexOf(c)).filter(i=>i>=0),ic=ix.length>1?X.ioc(ix):0,all={};for(const c of ch)if(c.trim())all[c]=(all[c]||0)+1;
  const want=rune?.0615:ru?.0553:.0667,flat=1/A.length,out=[];
  let say='';if(ix.length>=30){const q=(ic-flat)/(want-flat);say=q>.75?'Частоты букв как у обычного языка: это перестановка, простая замена или сдвиг.':q<.35?'Буквы встречаются почти поровну: ключ-слово (Виженер), сложный шифр или случайные буквы. Смотрите период ниже.':'Между обычным языком и ровным распределением: короткий ключ, шифр парами букв вроде Плейфера или мало текста.'}else if(ix.length)say='Букв меньше тридцати, статистика ненадёжна.';
  if(say)out.push(U.msg(say));
  out.push(U.kv([['Всего знаков',ch.length.toLocaleString('ru')],['Букв',L.length.toLocaleString('ru')],['Разных знаков',String(Object.keys(all).length)],['Слов',String(t.trim().split(/\s+/).length)],ix.length>1&&['Индекс совпадений',`${num(ic,4)} (язык ${num(want,4)}, случайные буквы ${num(flat,4)})`],['Энтропия',num(X.entropy(ch),2)+' бита на знак']].filter(Boolean)));
  if(L.length)out.push(h('h3',null,'Частоты букв'),bars(A.map(c=>[c,cnt[c]||0,0,`${c}: ${cnt[c]||0}, ${pct((cnt[c]||0)/L.length)}`])));
  const oth=Object.entries(all).sort((a,b)=>b[1]-a[1]).slice(0,40);if(!L.length||oth.length>A.length)out.push(h('h3',null,'Самые частые знаки'),bars(oth));
  if(ix.length>=40){const p=X.periodIC(ix,Math.min(30,ix.length/5|0)),mx=p.reduce((a,b)=>b[1]>a[1]?b:a,[0,0]);const thr=flat+(want-flat)*.7;const hit=p.find(x=>x[1]>thr);
    out.push(h('h3',null,'Длина ключа'),h('p',null,ic>thr?'Текст ровный без деления на столбцы, искать длину ключа не нужно.':hit?`Похоже на ключ длиной ${hit[0]}: высокие столбики повторяются через равные промежутки.`:'Явного периода нет.'),bars(p.map(([k,v])=>[k,Math.max(0,v-flat*.6),v>thr,`длина ${k}: ${num(v,4)}`])));
    const ks=X.kasiski(L.join(''));if(ks.length)out.push(h('p',null,h('b',null,'Метод Касиски: '),ks.slice(0,8).map(([k,c])=>`${k} (${c})`).join(', ')))}
  if(L.length>=20)out.push(h('.cols',null,[[2,'Пары букв'],[3,'Тройки букв']].map(([n,l])=>{const g=grams(L,n);return h('div',null,h('h3',null,l),h('p.mono',null,g.length?g.map(x=>`${x[0]} ${x[1]}`).join('   '):'Повторов нет.'))})));
  const hid=[...X.hidden(t),...X.zerow(t)].filter(x=>x[1]&&x[1].length>2);if(hid.length)out.push(h('h3',null,'Если прятали в самом тексте'),hid.slice(0,16).map(([l,s])=>U.out(s,{step:l,meta:[h('b',null,l)]})));
  const hg=X.homog(t);if(hg.found.length)out.push(h('h3',null,'Буквы-двойники'),h('p',null,`Нашлись буквы другого алфавита, похожие на обычные: ${hg.found.length}. Так прячут биты или метки.`),h('p.mono',null,hg.found.slice(0,80).map(x=>Array.isArray(x)?x.join(' '):typeof x==='object'?Object.values(x).join(' '):x).join('  ')));
  box.replaceChildren(...out.flat(2))}}});
