// Вкладка «Авто»: сама перебирает кодировки, шифры и ключи
U.tab('auto','Авто',root=>{
const res=h('div',{'aria-live':'polite'}),side=h('div'),keys=h('input',{type:'text',id:'autoKeys',placeholder:'cicada, prime, имя друга',value:U.store.get('keys','')}),deep=U.chk('Искать дольше',U.store.get('deep',false),v=>{U.store.set('deep',v);go()},'autoDeep');
let job=0;
const name=x=>x.chain.filter(c=>!c.hide).map(c=>c.l).join(' → ')||'Текст читается как есть';
const extra=r=>{const a=[...new Set([...(r.extra||[]),...(r.notes||[])])];side.replaceChildren(...a.length?[h('h3',null,'Что заметно в тексте'),a.map(s=>U.msg(s))]:[])};
const draw=(r,fin)=>{extra(r);const L=r.res.filter((x,i)=>i<1||x.score>1);
  if(!L.length)return res.replaceChildren(U.msg(h('p',null,h('b',null,'Прочитать не удалось.')),h('p',null,'Попробуйте вписать возможные ключи выше, включить «Искать дольше» или взять метод вручную на вкладке «Взлом». На вкладке «Анализ» видно, на что текст похож.')));
  res.replaceChildren(...L.map((x,i)=>{const last=[...x.chain].reverse().find(c=>c.id&&X.by[c.id]&&!c.hide);
    return U.out(x.t,{sp:x.sp,top:i===0,step:name(x),meta:[h('b',null,name(x)),U.sure(x.score)],notes:x.notes,more:[x.file&&h('button.lnk',{onclick:()=>{U.show('files');U.fileIn(X.unhex(x.file.hex),'из шифра.'+x.file.e)}},'Открыть файл '+x.file.e.toUpperCase()),last&&x.chain.filter(c=>c.id&&!c.hide).length===1&&h('button.lnk',{onclick:()=>U.open(last.id,last.p)},'Открыть шифр')]})}))};
const go=async()=>{const t=U.text,me=++job;res.job?.stop?.();if(!t.trim()){side.replaceChildren();res.replaceChildren(U.msg('Вставьте шифр в поле наверху или нажмите «Пример».'));return}
  const o={ms:3000,keys:keys.value};
  await U.run(res,tick=>U.job('auto',[t,o],tick),async r=>{if(me!==job)return;const top=r.res[0]?.score||0;if((top>6||r.plain)&&!deep.box.checked)return draw(r,1);
    // быстрый проход не дал уверенного ответа: идём глубже, показав найденное
    draw(r);const more=h('div');if(r.res.length)res.prepend(more);else res.replaceChildren(more);
    await U.run(more,tick=>{const j=U.job('auto',[t,{...o,deep:1,ms:deep.box.checked?60000:25000}],tick);res.job=j;return j},r2=>{if(me===job)draw(r2,1)})})};
keys.oninput=U.deb(()=>{U.store.set('keys',keys.value);go()},600);
root.append(...U.head('Авторазбор','Программа сама снимает слои: кодировки, азбуки, сдвиги, замены, перестановки и ключи из словаря. Сверху самый осмысленный ответ.'),
  h('.row',null,U.f('Возможные ключи и слова-подсказки',keys,'.grow'),deep),res,side);
return{input:go}});
