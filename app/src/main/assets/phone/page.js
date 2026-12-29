// Glassio's phone remote. The strings in single quotes: no apostrophes in them (’ instead), or none of this runs.
var T=new URLSearchParams(location.search).get('t')||'';
var I={back:'<path d="M15 5l-7 7 7 7"/>',home:'<path d="M4 11l8-7 8 7v8a1 1 0 0 1-1 1h-4v-6H9v6H5a1 1 0 0 1-1-1z"/>',pause:'<path d="M8 5v14M16 5v14" stroke-width="3.4"/>',play:'<path d="M7 4.5v15l12-7.5z" fill="currentColor"/>',minus:'<path d="M6 12h12"/>',plus:'<path d="M12 6v12M6 12h12"/>',
search:'<circle cx="11" cy="11" r="6.5"/><path d="M16 16l4.5 4.5"/>',grid:'<rect x="4" y="4" width="6.5" height="6.5" rx="1.8"/><rect x="13.5" y="4" width="6.5" height="6.5" rx="1.8"/><rect x="4" y="13.5" width="6.5" height="6.5" rx="1.8"/><rect x="13.5" y="13.5" width="6.5" height="6.5" rx="1.8"/>',
power:'<path d="M12 3v8M6.6 6.8a7.6 7.6 0 1 0 10.8 0"/>',down:'<path d="M6 9l6 6 6-6"/>',up:'<path d="M6 15l6-6 6 6"/>',left:'<path d="M15 6l-6 6 6 6"/>',right:'<path d="M9 6l6 6-6 6"/>',cc:'<rect x="3" y="5" width="18" height="14" rx="3"/><path d="M7 11h3M13 11h4M7 15h6M16 15h1"/>',
list:'<path d="M4 6h16M4 12h16M4 18h10"/>',next:'<path d="M6 5l10 7-10 7zM19 5v14"/>',prev:'<path d="M18 5L8 12l10 7zM5 5v14"/>',info:'<circle cx="12" cy="12" r="8.5"/><path d="M12 11v5M12 7.6v.2"/>',guide:'<rect x="3" y="5" width="18" height="14" rx="2.5"/><path d="M3 10h18M9 10v9"/>',
rec:'<circle cx="12" cy="12" r="8.5"/><circle cx="12" cy="12" r="3.4" fill="currentColor"/>',swap:'<path d="M4 8h14l-3-3M20 16H6l3 3"/>',
b10:'<path d="M5 12a7.5 7.5 0 1 0 2.6-5.7M7.6 2.8v3.8h3.8"/><text x="12.4" y="15.6" text-anchor="middle" font-size="7.6" font-weight="700" fill="currentColor" stroke="none">10</text>',
f10:'<path d="M19 12a7.5 7.5 0 1 1-2.6-5.7M16.4 2.8v3.8h-3.8"/><text x="11.6" y="15.6" text-anchor="middle" font-size="7.6" font-weight="700" fill="currentColor" stroke="none">10</text>',
x:'<path d="M6 6l12 12M18 6L6 18"/>',check:'<path d="M5 12.5l4.5 4.5L19 7.5"/>',moon:'<path d="M20 14.5A8.5 8.5 0 0 1 9.5 4 8.5 8.5 0 1 0 20 14.5z"/>',tv:'<rect x="3" y="5" width="18" height="12" rx="2"/><path d="M8 21h8"/>',wifi:'<path d="M3 9.5a13 13 0 0 1 18 0M6.5 13a8 8 0 0 1 11 0M12 17.6v.2"/>',
user:'<circle cx="12" cy="8.5" r="4"/><path d="M4.5 20c1-4 4-5.5 7.5-5.5s6.5 1.5 7.5 5.5"/>',cloud:'<path d="M7 18a4.5 4.5 0 0 1-.4-9 6 6 0 0 1 11.5 1.500A3.800 3.800 0 0 1 17.500 18z"/>',puzzle:'<rect x="4" y="4" width="16" height="16" rx="4"/><path d="M12 8v8M8 12h8"/>',bell:'<path d="M6 16V11a6 6 0 0 1 12 0v5l1.500 2h-15zM10 20.500h4"/>',
house:'<path d="M4 11l8-7 8 7v9H4z"/>',speaker:'<path d="M4 9.500v5h3.500L12 18.500v-13L7.500 9.500zM15.500 9a4 4 0 0 1 0 6M18 6.500a8 8 0 0 1 0 11"/>',mute:'<path d="M4 9.500v5h3.500L12 18.500v-13L7.500 9.500zM16 9.500l5 5M21 9.500l-5 5"/>',cal:'<rect x="4" y="5" width="16" height="15" rx="3"/><path d="M4 10h16M8.500 3v4M15.500 3v4"/>',keyb:'<rect x="3" y="6" width="18" height="12" rx="2.500"/><path d="M7 10h.1M10.500 10h.1M14 10h.1M17 10h.1M8 14h8"/>'};
function $(i){return document.getElementById(i)}
function v(i){return $(i).value.trim()}
function ic(n){var s=document.createElementNS('http://www.w3.org/2000/svg','svg');s.setAttribute('viewBox','0 0 24 24');s.setAttribute('aria-hidden','true');s.innerHTML=I[n]||'';return s}
// h('button.chip',{onclick:f},'text',node): what comes from the TV only ever goes in as text.
function h(t,a){var p=t.split('.'),e=document.createElement(p[0]);if(p.length>1)e.className=p.slice(1).join(' ');
for(var n in a||{}){var x=a[n];if(x===undefined||x===null||x===false)continue;if(n.slice(0,2)=='on')e[n]=x;else if(n=='label')e.setAttribute('aria-label',x);else if(n=='src')e.src=x;else if(n=='style')e.style.cssText=x;else e.setAttribute(n,x)}
for(var i=2;i<arguments.length;i++)add(e,arguments[i]);return e}
function add(e,c){if(c===null||c===undefined||c===false||c==='')return;if(Array.isArray(c))c.forEach(function(x){add(e,x)});else e.appendChild(typeof c=='object'?c:document.createTextNode(c))}
function fill(e){e.textContent='';for(var i=1;i<arguments.length;i++)add(e,arguments[i])}
document.querySelectorAll('svg[data-i]').forEach(function(s){s.setAttribute('viewBox','0 0 24 24');s.setAttribute('aria-hidden','true');s.innerHTML=I[s.dataset.i]});

// MARK: talking to the TV
var msgT=0;
function say(t,ok){var m=$('msg');m.textContent=t||'';m.className=ok===false?'bad':'';clearTimeout(msgT);if(t)msgT=setTimeout(function(){m.textContent=''},ok===false?4200:2400)}
function url(p){return p+(p.indexOf('?')<0?'?':'&')+'t='+encodeURIComponent(T)}
function pic(u){return u&&u[0]=='/'?url(u):u||''}
function ask(p,b,ms){var c=new AbortController(),t=setTimeout(function(){c.abort()},ms||30000),o={signal:c.signal};if(b){o.method='POST';o.headers={'Content-Type':'application/json'};o.body=JSON.stringify(b)}
return fetch(url(p),o).then(function(r){return r.json()}).finally(function(){clearTimeout(t)})}
function cannot(){say('Can’t reach the TV',false)}
function send(p,b,clear,quiet){return ask(p,b).then(function(r){if(!r.ok)say(r.error||'It didn’t work',false);else{if(r.message&&!quiet)say(r.message);if(clear)$(clear).value='';if(cur()&&cur().slice(0,4)=='set-')load();soon()}return r}).catch(function(){cannot();return {ok:false}})}

var N=null,at=0,miss=0,busy=false,pollT=0,held=0;
function soon(){clearTimeout(pollT);pollT=setTimeout(poll,350)}
function poll(now){clearTimeout(pollT);if(busy||document.hidden){pollT=setTimeout(poll,1000);return}busy=true;var began=Date.now();
ask('/api/now',null,6000).then(function(d){miss=0;if(d.ok===false)throw 0;if(began>held)take(d)}).catch(function(){miss++;if(miss>1||!N||now)lost(true)}).finally(function(){busy=false;clearTimeout(pollT);pollT=setTimeout(poll,miss?2000:1000)})}
document.addEventListener('visibilitychange',function(){if(!document.hidden){miss=0;poll()}});
function lost(on){$('remote').classList.toggle('lost',on);$('gone').classList.toggle('hide',!on);if(on){$('gonet').textContent='Can’t reach '+(N?N.name:'the TV');$('type').classList.add('hide');picture('')}}

// Buttons pressed faster than the TV takes them go together, in their order.
var kq=[],kb=false;
function k(key){kq.push(key);keysGo()}
function keysGo(){if(kb||!kq.length)return;kb=true;var l=kq.splice(0,30);ask('/api/key',{keys:l}).then(function(r){if(!r.ok)say(r.error,false)}).catch(cannot).finally(function(){kb=false;soon();keysGo()})}
function player(b,quiet){return ask('/api/player',b).then(function(r){if(!r.ok)say(r.error||'It didn’t work',false);else if(r.mode&&!quiet&&N&&N.mode==r.mode){for(var x in r)N[x]=r[x];if(!r.skip)delete N.skip;at=Date.now();draw()}soon();return r}).catch(function(){cannot();return {}})}
function buzz(){if(navigator.vibrate)navigator.vibrate(8)}

// MARK: what's on
function take(d){N=d;at=Date.now();lost(false);
var root=document.documentElement;root.classList.toggle('light',d.look=='light');root.classList.toggle('black',d.look=='black');
$('name').textContent=d.name;$('tvn').textContent=d.name;var w=d.who||{},m=$('me');m.classList.remove('hide');m.textContent=first(w.name);m.style.background=w.color||'#444';
if(Date.now()-volAt>1500)$('vol').textContent=d.volume;
var off=d.mode=='off';$('remote').classList.toggle('off',off);$('off').classList.toggle('hide',!off);
typing(off?null:d.typing);draw();if(cur()=='browse')mini()}
function first(n){return (n||'?').trim().slice(0,1).toUpperCase()}
function clock(ms){var s=Math.max(0,Math.floor(ms/1000)),m=Math.floor(s/60)%60,x=Math.floor(s/3600);s%=60;return (x?x+':'+(m<10?'0':''):'')+m+':'+(s<10?'0':'')+s}
function hm(t){return new Date(t).toLocaleTimeString([],{hour:'numeric',minute:'2-digit'})}
function when(t){var d=new Date(t),n=new Date(),o=new Date(n.getFullYear(),n.getMonth(),n.getDate()+1);return (d.toDateString()==n.toDateString()?'Today':d.toDateString()==o.toDateString()?'Tomorrow':d.toLocaleDateString([],{weekday:'long'}))+', '+hm(t)}
function mins(ms){var m=Math.max(1,Math.round(ms/60000));return m<60?m+' min':Math.floor(m/60)+' h'+(m%60?' '+m%60+' min':'')}
var side=0,shown='';
function picture(u){if(u==shown)return;shown=u;var p=$('pic').children;$('pic').classList.toggle('has',!!u);if(!u){p[0].className=p[1].className='';return}var to=p[1-side],from=p[side];to.onload=function(){if(shown!=u)return;to.className='in';from.className='';side=1-side};to.onerror=function(){if(shown==u){from.className='';$('pic').classList.remove('has')}};to.src=pic(u)}
function chip(i,t,f,c){return h('button.chip'+(c||''),{onclick:f,label:t},i?ic(i):null,t)}
function only(i,t,f){return h('button.chip.only',{onclick:f,label:t,title:t},ic(i))}
function ten(d){return h('button.ten',{label:d<0?'Back 10 seconds':'Forward 10 seconds',onclick:function(){by(d*10000)}},ic(d<0?'b10':'f10'))}
function head(t,logo,c){if(logo&&!document.documentElement.classList.contains('light')){var i=h('img.logo',{src:pic(logo),alt:t});i.onerror=function(){i.replaceWith(h('h1.two'+(c||''),{},t))};return i}return h('h1.two'+(c||''),{},t)}
var SK={recap:'Skip recap',intro:'Skip intro',credits:'Skip credits',preview:'Skip preview'},SCR={Home:'Home',Settings:'Settings',Library:'My List',LiveTv:'Live TV',Following:'Following',Search:'Search',Title:'Home',Today:'Today'};

// The top half is built again only when something on it changed; where a film is moves on by itself (tick).
var drawn='';
function draw(){var d=N;if(!d||drag)return;var m=d.mode,music=d.music;
var paused=m=='watch'||m=='live'?d.paused:music?music.paused:true;if(d.loading)paused=false;var pi=paused?'play':'pause',pp=$('pp');if(pp.dataset.v!=pi){pp.dataset.v=pi;fill(pp,ic(pi));pp.setAttribute('aria-label',paused?'Play':'Pause')}
var item=m=='home'?d.item:null,app=m=='app'||m=='home'&&!item;
picture(m=='off'?'':item?item.art||item.poster:m=='watch'||m=='live'?d.art:app&&music?music.art:'');
var sig=JSON.stringify([m,d.look,d.title,d.sub,d.logo,d.many,d.next,d.nextName,d.nextAt,d.skip,d.failed,d.marks,d.channel,d.num,d.id,d.start,d.end,d.past,d.behind,d.recording,d.canRecord,d.last,d.dur>0,item,app&&music?[music.title,music.sub,music.dur]:0,d.screen]);
if(sig==drawn){tick();return}drawn=sig;var s=$('stage');
if(item)fill(s,h('div.eye',{},'Selected on the TV'),head(item.title,item.logo,'.big'),item.meta?h('div.meta.cut',{},item.meta):null,
h('div.row',{},chip('play',item.act,function(){send('/api/title/play',{key:item.key})},'.main'),item.own?chip('info','More info',function(){openTitle(item)}):null,item.own?only(item.mine?'check':'plus',item.mine?'Remove from My List':'Add to My List',function(){list(item)}):null));
else if(m=='watch')fill(s,head(d.title,d.logo),d.sub?h('div.meta.cut',{},d.sub):null,line(true),
h('div.row',{},d.skip?chip('next',SK[d.skip]||'Skip',function(){player({do:'skip'})},'.main'):d.next?chip('next',d.nextName||'Next episode',function(){player({do:'next'})},'.main'):[ten(-1),ten(1)],h('span.gap'),d.many?chip('list','Episodes',episodeSheet):null,only('cc','Audio and subtitles',trackSheet)));
else if(m=='live'){var pr=d.end>d.start;fill(s,h('div.ch',{},h('div',{},h('div.row',{},h('span.badge',{},d.past?'CATCH-UP':d.behind?'BEHIND LIVE':'LIVE'),d.num>0?h('b',{style:'font-weight:600'},d.num):null,h('span.cut',{style:'font-weight:600'},d.channel||'Live TV')),h('h1.live.two',{},d.title||d.channel||'Live TV'),pr?h('div.meta.cut',{id:'lt'}):null),
d.id?h('div.rock',{role:'group',label:'Channel'},h('button',{label:'Channel up',onclick:function(){player({do:'up'})}},ic('up')),'CH',h('button',{label:'Channel down',onclick:function(){player({do:'down'})}},ic('down'))):null),
d.dur>0?line(true):pr?h('div.thin',{},h('i',{id:'lp'})):null,d.next&&!d.behind?h('div.meta.cut.nx',{},'Next: '+d.next+', '+hm(d.nextAt)):null,
h('div.row.live',{},d.behind||d.past?chip('','Back to live',function(){player({do:'live'})},'.main'):d.last?chip('','Last channel',function(){player({do:'last'})}):null,chip('','Guide',function(){player({do:'guide'})}),d.canRecord||d.recording?only('rec',d.recording?'Recording: change it on the TV':'Record',function(){player({do:'record'})}):null,only('cc','Audio and subtitles',trackSheet)));
if(d.recording){var r=s.querySelector('[title^=Recording]');if(r)r.style.color='#ff6b6b'}}
else if(app&&music)fill(s,h('div.eye',{},m=='home'?'Playing':d.title||music.app),h('h1.two',{},music.title),music.sub?h('div.meta.cut',{},music.sub):null,music.dur>0?line(false):null,
h('div.row',{},only('prev','Previous',function(){k('prev')}),ten(-1),ten(1),only('next','Next',function(){k('next')}),h('span.gap'),only('keyb','Keyboard',typeOpen)));
else if(app)fill(s,h('div.eye',{},'On the TV'),h('h1.big.two',{},m=='home'?SCR[d.screen]||'Home':d.title||'Another app'),
m=='home'?null:h('div.row',{},ten(-1),ten(1),only('cc','Subtitles',function(){k('captions')}),chip('keyb','Keyboard',typeOpen)));
else if(m=='plain')fill(s,h('div.row',{},ten(-1),ten(1),only('cc','Subtitles',function(){k('captions')}),only('guide','Guide',function(){k('guide')}),only('keyb','Keyboard',typeOpen)));
else fill(s);tick()}

// MARK: the timeline
var drag=null,ahead=0,aheadAt=0;
function pos(){var d=N,m=d.mode;var x=m=='watch'||m=='live'?d:d.music;if(!x)return 0;if(Date.now()-aheadAt<2500)return ahead;return Math.min(x.dur||0,(x.pos||0)+(x.paused||x.loading?0:Date.now()-at))}
function len(){var d=N;return d.mode=='watch'||d.mode=='live'?d.dur||0:d.music?d.music.dur||0:0}
function line(can){var L=len(),l=h('div.line'+(can&&L>0?'':'.still'),{id:'line'},h('div.t'),(N.marks||[]).map(function(x){return h('div.m',{style:'left:'+100*x.from/L+'%;width:'+Math.max(0,100*(Math.min(x.to,L)-x.from)/L)+'%'})}),h('div.f',{id:'lf'}),h('div.k',{id:'lk0'}));
if(can&&L>0){l.tabIndex=0;l.setAttribute('role','slider');l.setAttribute('aria-label','Where you are');l.setAttribute('aria-valuemin',0);l.setAttribute('aria-valuemax',Math.round(L/1000));
var put=function(e){var r=l.getBoundingClientRect();drag.to=Math.max(0,Math.min(1,(e.clientX-r.left)/r.width))*len();tick()};
l.onpointerdown=function(e){drag={to:0};l.setPointerCapture(e.pointerId);put(e)};l.onpointermove=function(e){if(drag)put(e)};
l.onpointerup=function(){if(!drag)return;var to=Math.round(drag.to);drag=null;seek(to)};l.onpointercancel=function(){drag=null;tick()};
l.onkeydown=function(e){if(e.key=='ArrowLeft'||e.key=='ArrowRight'){e.preventDefault();by(e.key=='ArrowLeft'?-10000:10000)}}}
return h('div',{},l,h('div.times',{},h('span',{id:'ta'}),h('span',{id:'tb'})))}
function seek(to){ahead=to;aheadAt=Date.now();buzz();tick();player({do:'seek',to:to}).then(function(){aheadAt=0})}
// Tapped a few times in a row: one move of them all together.
var byMs=0,byB=false;
function by(ms){buzz();if(N&&(N.mode=='watch'||N.mode=='live'&&N.dur>0)){ahead=Math.max(0,Math.min(len(),pos()+ms));aheadAt=Date.now();tick()}byMs+=ms;byGo()}
function byGo(){if(byB||!byMs)return;byB=true;var x=byMs;byMs=0;player({do:'by',ms:x},true).finally(function(){byB=false;if(byMs)byGo()})}
function tick(){if(!N)return;var f=$('lf');if(f){var L=len(),p=drag?drag.to:pos(),x=L>0?100*p/L:0;f.style.width=x+'%';$('lk0').style.left=x+'%';$('ta').textContent=clock(p);$('tb').textContent=L>0?'−'+clock(L-p):'';$('line').setAttribute('aria-valuenow',Math.round(p/1000));$('line').setAttribute('aria-valuetext',clock(p))}
if(N.mode=='live'&&N.end>N.start){var n=Date.now(),a=$('lt'),b=$('lp');if(a)a.textContent=hm(N.start)+' – '+hm(N.end)+(!N.past&&n<N.end?' · '+mins(N.end-n)+' left':'');if(b)b.style.width=Math.max(0,Math.min(100,100*(n-N.start)/(N.end-N.start)))+'%'}}
setInterval(function(){if(!document.hidden&&!drag)tick()},500);
function toggle(){buzz();if(N&&(N.mode=='watch'||N.mode=='live')){N.paused=!N.paused;N.pos=pos();at=held=Date.now();draw()}else if(N&&N.music){N.music.paused=!N.music.paused;at=held=Date.now();draw()}player({do:'toggle'},true)}
var volAt=0;
function vol(d){buzz();var n=parseInt($('vol').textContent,10);if(!isNaN(n))$('vol').textContent=Math.max(0,n+d);volAt=Date.now();k(d>0?'volup':'voldown')}
function list(x){var on=!x.mine;x.mine=on;send('/api/title/list',{key:x.key,on:on}).then(function(r){if(!r.ok)x.mine=!on;drawn='';draw();if(cur()=='title')titleDraw()})}

// MARK: the pad: a swipe is an arrow, a tap its middle for OK or its edges for arrows; held, an edge goes on and the middle is a long OK
function tapKey(x,y,w,t){var dx=x-w/2,dy=y-t/2,r=Math.min(72,t/3.2);if(dx*dx+dy*dy<=r*r)return 'ok';return Math.abs(dx)/w>Math.abs(dy)/t?(dx>0?'right':'left'):(dy>0?'down':'up')}
function press(key){buzz();var b=$('pad').querySelector('[data-k='+key.replace('hold','ok')+']');if(b){b.classList.add('lit');setTimeout(function(){b.classList.remove('lit')},140)}
if(N&&N.mode=='watch'&&(key=='left'||key=='right')){sideMs+=key=='left'?-10000:10000;sideGo()}else k(key)}
var sideMs=0,sideB=false;
function sideGo(){if(sideB||!sideMs)return;sideB=true;var x=sideMs;sideMs=0;player({do:'side',ms:x}).finally(function(){sideB=false;sideGo()})}
(function(){var pad=$('pad'),STEP=46,on=null;
function stop(){if(on){clearTimeout(on.t);clearInterval(on.r);var d=on.dot;d.style.opacity=0;setTimeout(function(){d.remove()},260);on=null}}
pad.addEventListener('pointerdown',function(e){if(on)return;var b=pad.getBoundingClientRect(),x=e.clientX-b.left,y=e.clientY-b.top;pad.setPointerCapture(e.pointerId);
on={x:e.clientX,y:e.clientY,moved:false,key:tapKey(x,y,b.width,b.height),dot:h('span.touch',{style:'left:'+x+'px;top:'+y+'px'})};pad.appendChild(on.dot);var me=on;
on.t=setTimeout(function(){if(on!=me||me.moved)return;me.moved=true;if(me.key=='ok')press('hold');else{press(me.key);me.r=setInterval(function(){press(me.key)},220)}},550)});
pad.addEventListener('pointermove',function(e){if(!on)return;var b=pad.getBoundingClientRect(),dx=e.clientX-on.x,dy=e.clientY-on.y;on.dot.style.left=(e.clientX-b.left)+'px';on.dot.style.top=(e.clientY-b.top)+'px';
if(on.r||Math.abs(dx)<STEP&&Math.abs(dy)<STEP)return;clearTimeout(on.t);on.moved=true;press(Math.abs(dx)>Math.abs(dy)?(dx>0?'right':'left'):(dy>0?'down':'up'));on.x=e.clientX;on.y=e.clientY});
pad.addEventListener('pointerup',function(){if(!on)return;if(!on.moved)press(on.key);stop()});pad.addEventListener('pointercancel',stop);
pad.querySelectorAll('button').forEach(function(b){b.addEventListener('click',function(e){if(e.detail===0)press(b.dataset.k)})})})();

// MARK: typing
var tyOn=false,tyBy=false,tyAway=false,tyWas='',tyB=false,tyWait=null,tyAt=0,tyKey='';
function typing(t){if(!t){tyAway=false;tyKey='';if(!tyBy)tyShow(false);return}
var key=t.other?'other':t.title+t.secret;if(key!=tyKey){tyKey=key;tyAway=false;tyWas=t.text||'';$('say').value=tyWas}
if(tyAway)return;var i=$('say');i.type=t.secret?'password':'text';
$('typew').textContent=t.other||!t.title?(N.title||'The TV')+' is waiting for words.':'The TV is asking for: '+t.title;
if(!t.other&&!t.secret&&!tyB&&!tyWait&&Date.now()-tyAt>1500&&i.value!=t.text)i.value=tyWas=t.text||'';tyShow(true)}
function tyShow(on){if(tyOn==on)return;tyOn=on;$('type').classList.toggle('hide',!on);['stage','pad','keys','dock'].forEach(function(x){$(x).classList.toggle('hide',on)});if(on&&!cur())$('say').focus()}
function typeOpen(){tyBy=true;tyAway=false;tyWas='';$('say').value='';$('say').type='text';$('typew').textContent='Opens its text box? Your words go there.';closeAll();tyShow(true)}
function typeAway(){tyBy=false;tyAway=true;tyShow(false)}
function typed(){tyAt=Date.now();tyWait={};tySend()}
function typeClear(){$('say').value='';tyAt=Date.now();tyWait={clear:true};tySend();$('say').focus()}
function typeGo(){tyAt=Date.now();tyWait={go:true};tySend();if(tyBy)typeAway();$('say').blur()}
function tySend(){if(tyB||!tyWait)return;var o=tyWait,t=$('say').value;tyWait=null;tyB=true;ask('/api/type',{was:tyWas,text:t,go:!!o.go,clear:!!o.clear}).then(function(r){if(!r.ok)say(r.error,false);else{if(r.message)say(r.message,false);tyWas=t}}).catch(cannot).finally(function(){tyB=false;if(tyWait)tySend();else soon()})}

// MARK: pages over the remote, closed by the phone's own Back too
var stack=[];
function cur(){return stack[stack.length-1]||''}
function show(){['find','title','browse','tv'].concat(SETS).forEach(function(p){$(p).classList.toggle('hide',stack.indexOf(p)<0||p!=stack.filter(function(x){return x!='veil'}).slice(-1)[0])});$('veil').classList.toggle('hide',cur()!='veil')}
function go(p){if(cur()==p)return;stack.push(p);history.pushState({n:stack.length},'');show();if(p!='veil')$(p).scrollTop=0;if(OPEN[p])OPEN[p]()}
function back(){if(stack.length)history.back()}

window.addEventListener('popstate',function(e){stack.length=Math.min(stack.length,e.state&&e.state.n||0);show();if(cur()=='title')titleDraw()});
function closeAll(){if(stack.length)history.go(-stack.length)}
function sheet(t){var s=$('sheet');s.setAttribute('aria-label',t);fill(s,h('div.bar',{},h('h1',{},t),h('button.round',{label:'Close',onclick:back},ic('x'))));for(var i=1;i<arguments.length;i++)add(s,arguments[i]);if(cur()!='veil')go('veil')}
function opt(t,sub,on,f){return h('button'+(on?'.on':''),{onclick:f,'aria-pressed':on?'true':'false'},h('span',{},t,sub?h('small',{},sub):null),on?ic('check'):null)}
function stepper(t,val,f){return h('div.step',{},t,h('div',{role:'group',label:t},h('button',{label:t+': less',onclick:function(){f(-1)}},ic('minus')),h('span',{},val),h('button',{label:t+': more',onclick:function(){f(1)}},ic('plus'))))}

function trackSheet(){player({do:'tracks'},true).then(function(d){if(!d.ok)return;var a=d.audio||[],s=d.subs||[];
var set=function(b){player(b,true).then(function(){setTimeout(trackSheetIn,250)})};
var size={S:'Small',M:'Medium',L:'Large',XL:'Largest'};
sheet('Audio and subtitles',s.length?h('div.opts',{},h('h2',{},'Subtitles'),opt('Off','',!s.some(function(x){return x.on}),function(){set({do:'track',audio:false,at:-1})}),s.map(function(x,i){return opt(x.name,x.sub,x.on,function(){set({do:'track',audio:false,at:i})})})):h('p',{},'There are no subtitles here.'),
s.length&&d.size?stepper('Size',size[d.size]||d.size,function(n){set({do:'size',dir:n})}):null,s.length&&d.timing?stepper('Timing',d.timing,function(n){set({do:'timing',dir:n})}):null,
a.length?h('div.opts',{},h('h2',{},'Audio'),a.map(function(x,i){return opt(x.name,x.sub,x.on,function(){set({do:'track',audio:true,at:i})})})):null)})}
function trackSheetIn(){if(cur()=='veil')trackSheet()}
function episodeSheet(){player({do:'episodes'},true).then(function(d){var l=d.list||[];if(!l.length)return;var sn=(l.find(function(x){return x.on})||l[0]).season;
var draw=function(){var all=l.map(function(x){return x.season}).filter(function(x,i,a){return a.indexOf(x)==i});
sheet('Episodes',all.length>1?h('div.tabs',{},all.map(function(n){return h('button.tab'+(n==sn?'.on':''),{onclick:function(){sn=n;draw()}},n?'Season '+n:'Specials')})):null,
h('div.opts',{},l.filter(function(x){return x.season==sn}).map(function(x){return opt(x.number+'. '+(x.name||'Episode '+x.number),x.minutes>0?x.minutes+' min':'',x.on,function(){back();if(!x.on)player({do:'episode',season:x.season,number:x.number})})})));var on=$('sheet').querySelector('.opts .on');if(on)on.scrollIntoView({block:'center'})};draw()})}

// MARK: finding
var FT=[['all','All'],['titles','Films and series'],['live','Live TV'],['people','People']],ft='all',F={},fT=0,fn=0;
function tabs(){fill($('ftabs'),FT.map(function(x){return h('button.tab'+(x[0]==ft?'.on':''),{onclick:function(){ft=x[0];tabs();findDraw()}},x[1])}))}
function findSoon(){clearTimeout(fT);fT=setTimeout(findGo,350)}
function findGo(){var q=v('fq'),n=++fn;F={q:q};if(q.length<2){findDraw();return}F.wait=2;findDraw();['titles','live'].forEach(function(p){ask('/api/find?part='+p+'&q='+encodeURIComponent(q)).then(function(r){if(n!=fn)return;if(!r.ok)throw 0;for(var x in r)if(x!='q')F[x]=r[x]}).catch(function(){if(n==fn)F.bad=true}).finally(function(){if(n==fn){F.wait--;findDraw()}})})}
function thumb(u,logo,c){var t=h('div.th'+(c||''));if(u){var i=h('img',{src:pic(u),alt:'',loading:'lazy'});i.onerror=function(){i.remove()};t.appendChild(i)}else if(logo){var l=h('img.lg',{src:pic(logo),alt:'',loading:'lazy'});l.onerror=function(){l.remove()};t.appendChild(l)}return t}
function titleItem(x){return h('div.item',{},h('button',{onclick:function(){openTitle(x)}},thumb(x.art||x.poster),h('span.tx',{},h('b.two',{},x.title),h('span.cut',{},[x.film?'Film':'Series',x.meta].filter(Boolean).join(' · ')))),h('button.do',{label:x.act+' '+x.title+' on the TV',onclick:function(){send('/api/title/play',{key:x.key})}},ic('play')))}
function liveItem(x,later){var bell=later&&h('button.do'+(x.remind?'.on':''),{label:x.remind?'Take the reminder off':'Remind me',onclick:function(){bell.disabled=true;ask('/api/remind',{id:x.id,start:x.start}).then(function(r){if(!r.ok)say(r.error,false);else{say(r.message);x.remind=r.remind}findDraw()}).catch(function(){cannot();findDraw()})}},ic(x.remind?'check':'bell'));
var watch=function(){send('/api/live/watch',{id:x.id})};
return h('div.item',{},h(later?'div.open':'button',later?{}:{onclick:watch},thumb(x.art,x.logo),h('span.tx',{},h('b.two',{},x.title||x.name),later?h('span.cut',{},when(x.start)+' · '+x.name):h('span.row',{},x.title?h('span.badge',{style:'color:#fff;font-size:12px'},'LIVE'):null,h('span.cut',{},(x.num>0?x.num+' ':'')+x.name)))),later?bell:h('button.do',{label:'Watch '+x.name+' on the TV',onclick:watch},ic('play')))}
function sec(t,l,f){return l&&l.length?h('div.group',{},h('h2',{},t),l.map(f)):null}
function findDraw(){var o=$('fout'),all=ft=='all',q=F.q||'';$('fshow').classList.toggle('hide',q.length<2||ft=='people');
if(q.length<2){fill(o,h('p',{style:'color:var(--dim)'},'Films, series, people, channels and what’s on them. Pick one and it plays on the TV.'));return}
var got=[all||ft=='live'?[sec('On now',F.on,function(x){return liveItem(x)}),sec('Channels',F.channels,function(x){return liveItem(x)})]:null,
all||ft=='titles'?sec('Films and series',F.titles,titleItem):null,all||ft=='live'?sec('Later on Live TV',F.later,function(x){return liveItem(x,true)}):null,
all||ft=='people'?sec('People',F.people,function(p){return h('div.item',{},h('button',{onclick:function(){person(p)}},thumb(p.photo,'','.p'),h('span.tx',{},h('b',{},p.name),h('span.cut',{},p.role))))}):null];
fill(o,got);if(!o.children.length)fill(o,h('p',{style:'color:var(--dim)'},F.wait?'Looking…':F.bad?'Can’t reach the TV. Try again in a moment.':'Nothing found for “'+q+'”.'))}
function person(p){sheet(p.name,h('p',{},'Looking…'));ask('/api/person?id='+p.id).then(function(r){if(cur()!='veil')return;var l=r.titles||[];sheet(p.name,l.length?h('div.group',{},l.map(titleItem)):h('p',{},'Nothing found.'))}).catch(cannot)}
function showThese(){var q=v('fq');if(q)send(ft=='live'?'/api/search':'/api/ask',{q:q}).then(function(r){if(r.ok)closeAll()})}

// MARK: a title
var tt=null;
function openTitle(x){var y={key:x.key,title:x.title,logo:x.logo,art:x.art,poster:x.poster,mine:x.mine,act:x.act,facts:x.meta,film:x.film,wait:true};tt=y;if(cur()=='veil'){stack[stack.length-1]='title';show();$('title').scrollTop=0;titleDraw()}else if(cur()=='title')titleDraw();else go('title');
ask('/api/title?key='+encodeURIComponent(x.key)).then(function(r){if(tt!=y)return;if(!r.ok)throw 0;r.mine=y.mine;tt=r;tt.sn=r.season||(r.seasons[0]||{}).n;if(tt.sn===0&&r.seasons[1])tt.sn=r.seasons[1].n;titleDraw()}).catch(function(){y.wait=false;titleDraw()})}
function titleDraw(){var x=tt;if(!x)return;var S=x.seasons||[],s=S.find(function(y){return y.n==x.sn})||S[0],u=x.art||x.poster;
fill($('title'),h('div.top',{},u?h('img.bg',{src:pic(u),alt:''}):null,u?h('i'):null,h('div.bar',{},h('button.round.over',{label:'Back',onclick:back},ic('back')),h('button.round.over',{label:x.mine?'Remove from My List':'Add to My List',onclick:function(){list(x)}},ic(x.mine?'check':'plus'))),head(x.title,x.logo),x.facts?h('div',{style:'font-size:15px'},x.facts):null),
h('div.group',{},h('button.wide',{onclick:function(){send('/api/title/play',{key:x.key})}},ic('tv'),h('span.cut',{},x.act+' on '+(N?N.name:'the TV'))),h('button.wide.soft',{onclick:function(){send('/api/title/open',{key:x.key})}},'Show its page on the TV')),
x.story?h('p.say',{},x.story):x.wait?h('p.soft',{},'One moment…'):null,x.cast?h('p.soft',{},'With '+x.cast):null,
S.length>1?h('div.tabs',{},S.map(function(y){return h('button.tab'+(y==s?'.on':''),{onclick:function(){x.sn=y.n;titleDraw()}},y.n?'Season '+y.n:'Specials')})):s?h('h2',{},'Season '+s.n):null,
s?h('div.group',{},s.episodes.map(function(e){var f=function(){send('/api/title/episode',{key:x.key,season:s.n,number:e.n,name:e.name||''})};var here=x.season==s.n&&x.episode==e.n;return h('div.item',{},h('button',{onclick:f},thumb(e.thumb),h('span.tx',{},h('b.two',{},e.n+'. '+(e.name||'Episode '+e.n)),here?h('span',{},'Where you are'):null)),h('button.do',{label:'Play episode '+e.n+' on the TV',onclick:f},ic('play')))})):null)}

// MARK: browse
var B=null,ALL=null;
function card(x,sub,live,p,f){var t=thumb(x.art||x.poster,x.logo);if(live)t.appendChild(h('span.badge',{},'LIVE'));if(p>0)t.appendChild(h('div.thin',{},h('i',{style:'width:'+Math.min(100,100*p)+'%'})));return h('button.card',{onclick:f},t,h('span.tx',{},h('b.cut',{},x.title||x.name),h('span.cut',{},sub)))}
function browse(){ask('/api/watch').then(function(d){B=d;browseDraw()}).catch(cannot);browseDraw();mini()}
function appBtn(a){var i=h('img',{src:url('/api/app/icon?shape=square&pkg='+encodeURIComponent(a.pkg)),alt:'',loading:'lazy'}),p=h('span.pic',{},i);i.onerror=function(){i.replaceWith(h('b',{style:'font-size:24px'},first(a.label)))};return h('button',{onclick:function(){send('/api/app/open',{pkg:a.pkg})}},p,h('span.cut',{},a.label))}
function browseDraw(){var d=B,o=$('bout');if(!d){fill(o,h('p',{style:'color:var(--dim)'},'One moment…'));return}var n=Date.now();
var row=function(t,l){return l.length?h('div.group',{},h('h2',{},t),h('div.hs',{},l)):null};
fill(o,row('Continue watching',d.keep.map(function(x){return card(x,x.live?'Live TV':x.sub,x.live,x.progress,function(){send('/api/cw/open',{key:x.key},null,true).then(function(r){if(r.ok)say('Opening '+r.message)})})})),
row('Your channels',(d.live||[]).map(function(x){return card(x,(x.num>0?x.num+' ':'')+x.name,x.live,x.end>x.start&&n>=x.start?(n-x.start)/(x.end-x.start):0,function(){send('/api/live/watch',{id:x.id})})})),
h('div.group',{},h('h2',{},'Apps'),h('div.apps',{},(ALL||d.apps.slice(0,7)).map(appBtn),ALL?null:h('button',{onclick:function(){ask('/api/state').then(function(s){ALL=s.apps;browseDraw()}).catch(cannot)}},h('span.pic',{},ic('grid')),h('span.cut',{},'All apps')))))}
var miniWas='';
function mini(){var d=N,x=!d?null:d.mode=='watch'?{t:d.title,a:d.art}:d.mode=='live'&&d.id?{t:d.title||d.channel,a:d.art}:d.music?{t:d.music.title,a:d.music.art}:null,b=$('mini');b.classList.toggle('hide',!x);if(!x){miniWas='';return}
var p=d.mode=='watch'||d.mode=='live'?d.paused:d.music.paused,s=JSON.stringify([x,p,d.name]);if(s==miniWas)return;miniWas=s;
fill(b,h('div.mini',{},h('button',{onclick:back,label:'Back to the remote'},thumb(x.a),h('span.tx',{},h('b.cut',{},x.t),h('span.cut',{},(p?'Paused on ':'Playing on ')+d.name))),h('button.do',{label:p?'Play':'Pause',onclick:function(){toggle();mini()}},ic(p?'play':'pause'))))}

// MARK: your TV
var TV=null,SETS=[].map.call(document.querySelectorAll('[id^=set-]'),function(p){p.insertBefore(h('div.bar',{},h('h1',{},p.dataset.t),h('button.round',{label:'Back',onclick:back},ic('x'))),p.firstChild);return p.id});
var OPEN={find:function(){tabs();findDraw();$('fq').focus()},title:titleDraw,browse:browse,tv:tvLoad};
SETS.forEach(function(s){OPEN[s]=load;var p=$(s);$('sets').appendChild(h('button',{onclick:function(){go(s)}},ic(p.dataset.ic),h('span',{},p.dataset.t),h('span.v',{id:'v-'+s}),ic('right')))});
[['menu','list','Menu'],['info','info','Info'],['guide','guide','Guide'],['mute','mute','Mute'],['chup','up','Channel up'],['chdown','down','Channel down'],['prev','prev','Previous'],['next','next','Next'],['rew','b10','Rewind'],['ff','f10','Forward'],['captions','cc','Subtitles'],['','keyb','Keyboard']].forEach(function(b){$('more').appendChild(h('button',{onclick:function(){if(b[0]){buzz();k(b[0])}else typeOpen()}},h('i',{},ic(b[1])),b[2]))});
function tvLoad(){ask('/api/tv').then(function(d){if(!d.ok)throw 0;TV=d;tvDraw()}).catch(cannot);load()}
function tvDraw(){var d=TV;$('whobox').classList.toggle('hide',d.profiles.length<2);
fill($('who'),d.profiles.map(function(p){return h('button'+(p.on?'.on':''),{'aria-pressed':p.on?'true':'false',onclick:function(){if(!p.on)send('/api/profile',{id:p.id},null,true).then(function(r){if(r.ok)say('Watching as '+p.name);tvLoad()})}},h('i',{style:'background:'+p.color},first(p.name)),h('span.cut',{},p.name))}));
$('slv').textContent=d.sleep>Date.now()?'At '+hm(d.sleep):'Off';$('inb').classList.toggle('hide',!d.inputs.length)}
function sleepSheet(){var on=TV&&TV.sleep>Date.now();var set=function(m){back();send('/api/sleep',{minutes:m}).then(tvLoad)};sheet('Sleep timer',h('div.opts',{},opt('Off','',!on,function(){set(0)}),[15,30,45,60,90,120].map(function(m){return opt(m<60?m+' minutes':m==60?'1 hour':m==90?'1 hour 30':'2 hours','',on&&TV.minutes==m,function(){set(m)})})))}
function screenSheet(){var f=function(p){back();send('/api/tv/page',{page:p})};sheet('Picture and sound',h('p',{},'Opens the TV’s own page. Change it there with the touchpad.'),h('div.opts',{},opt('Picture','',false,function(){f('picture')}),opt('Sound','',false,function(){f('sound')})))}
function inputSheet(){sheet('Input',h('div.opts',{},(TV?TV.inputs:[]).map(function(x){return opt(x.name,x.under,false,function(){back();send('/api/input',{id:x.id})})})))}

// MARK: setting it up from here
function copy(i){var t=$(i);t.select();try{document.execCommand('copy');say('Copied')}catch(e){}}
function lkShow(){var x=v('lk');$('ls').placeholder=x=='xtream'?'Server (http://example.com:8080)':x=='m3u'?'Playlist link':'Portal address';$('lu').placeholder=x=='xtream'?'Username':x=='m3u'?'Guide link (optional)':'MAC address (optional)';$('lp').classList.toggle('hide',x!='xtream')}
function save(text,name,type){var a=document.createElement('a');a.href=URL.createObjectURL(new Blob([text],{type:type}));a.download=name;document.body.appendChild(a);a.click();a.remove()}
function bk(){var c=v('bc');if(c.length<6){say('The code needs at least 6 characters',false);return}say('Making the backup… (a few seconds)');ask('/api/backup/make',{code:c},120000).then(function(r){if(!r.ok){say(r.error,false);return}save(r.file,r.name,'application/json');$('bc').value='';say('Backup downloaded (also saved in the TV’s Downloads)')}).catch(cannot)}
function rs(){var f=$('bkf').files[0],c=v('rc');if(!f){say('Choose the backup file first',false);return}if(!c){say('Type its code',false);return}if(!confirm('Replace Glassio’s settings on the TV with this backup?'))return;say('Restoring…');var fr=new FileReader();fr.onload=function(){ask('/api/backup/restore',{code:c,file:fr.result},120000).then(function(r){say(r.ok?r.message:r.error,r.ok);if(r.ok)$('rc').value=''}).catch(cannot)};fr.readAsText(f)}
function rep(){say('One moment…');ask('/api/report',{}).then(function(r){if(!r.ok){say(r.error,false);return}save(r.message,'glassio-report.txt','text/plain');say('Report downloaded')}).catch(cannot)}
function up(pkg,f){say('Uploading…');fetch(url('/api/icon/upload?pkg='+encodeURIComponent(pkg)),{method:'POST',body:f}).then(function(r){return r.json()}).then(function(r){say(r.ok?r.message:r.error,r.ok);load()}).catch(function(){say('Upload failed',false)})}
// The screensaver’s photos, one after the other.
function photos(){var all=[].slice.call($('phf').files),n=all.length,ok=0,last='';if(!n)return;var one=function(i){if(i>=n){$('phf').value='';say(ok==n?(n>1?n+' photos are on the TV':'The photo is on the TV'):ok+' of '+n+' sent. '+last,ok==n);load();return}
say('Sending '+(i+1)+' of '+n+'…');fetch(url('/api/bg/upload?use=0&name='+encodeURIComponent(all[i].name)),{method:'POST',body:all[i]}).then(function(r){return r.json()}).then(function(r){if(r.ok)ok++;else last=r.error}).catch(function(){last='Can’t reach the TV'}).finally(function(){one(i+1)})};one(0)}
function small(t,f,d){return h('button.small'+(d?'.d':''),{onclick:f},t)}
function haYaml(){var b=location.origin+'/api/ha/',q='?t='+encodeURIComponent(T),m='    method: post\n    content_type: "application/json"\n';
return 'rest_command:\n  glassio_tune:\n    url: "'+b+'tune'+q+'"\n'+m+'    payload: \'{"channel": "{{ channel }}"}\'\n'
+'  glassio_notify:\n    url: "'+b+'notify'+q+'"\n'+m+'    payload: \'{"title": "{{ title }}", "message": "{{ message }}", "image": "{{ image | default("") }}"}\'\n'
+'  glassio_pause:\n    url: "'+b+'pause'+q+'"\n'+m+'    payload: "{}"\n'
+'  glassio_play:\n    url: "'+b+'play'+q+'"\n'+m+'    payload: "{}"\n'}
function load(){$('hay').value=haYaml();ask('/api/state').then(function(d){
$('v-set-addons').textContent=d.addons.length||'';$('v-set-ha').textContent=d.haBase&&d.haToken?'Connected':'';$('v-set-cals').textContent=d.cals.length||'';
$('davs').textContent=d.dav?'Folder on '+d.dav+(d.davUser?' · '+d.davUser:'')+(d.davPass?' · password saved':'')+(d.davLast?' · last backup '+new Date(d.davLast).toLocaleString():''):'Not set';
if(d.dav)$('du').placeholder='Saved (type the address again to change it)';if(d.davUser&&!v('dn'))$('dn').value=d.davUser;
$('calbox').classList.toggle('hide',!d.calendar);if(d.calendar){var cu='webcal://'+location.host+url('/api/live/calendar.ics');$('calurl').value=cu;$('calsub').href=cu}
fill($('addons'),d.addons.map(function(x){return h('div.card2',{},h('b',{},x.name,x.account?h('span.tag',{},(x.from||'Nuvio')+' account'):null),h('small',{},x.host),x.account?null:h('div.row',{},small('Remove',function(){if(confirm('Remove '+x.name+'?'))send('/api/addon/remove',{url:x.url})},true)))}));
fill($('apps'),d.apps.map(function(x){var f=h('input',{type:'file',accept:'image/*',style:'display:none'});f.onchange=function(){if(f.files[0])up(x.pkg,f.files[0])};
return h('div.card2',{},h('b',{},x.label,x.custom?h('span.tag',{},'custom icon'):null),h('div.row',{},small('Open',function(){send('/api/app/open',{pkg:x.pkg})}),h('button.small',{label:'Move '+x.label+' up',onclick:function(){send('/api/app/move',{pkg:x.pkg,dir:-1})}},ic('up')),h('button.small',{label:'Move '+x.label+' down',onclick:function(){send('/api/app/move',{pkg:x.pkg,dir:1})}},ic('down')),
small('Icon link',function(){var u=prompt('Picture link');if(u)send('/api/icon/url',{pkg:x.pkg,url:u})}),small('Icon from phone',function(){f.click()}),f,x.custom?small('Reset icon',function(){send('/api/icon/reset',{pkg:x.pkg})},true):null))}));
$('tks').textContent=d.tmdb?'✓ Set':d.tmdbShared?'✓ Built in: paste your own to use it instead':'Not set';$('tk').placeholder=d.tmdb?'Saved (type a new one, or save it empty to remove)':'TMDB read access token';
$('hak').textContent=d.ha?'✓ Set':'Not set';$('ha').placeholder=d.ha?'Saved (type a new one to replace it)':'http://homeassistant.local:8123/api/webhook/your_id';
$('hab').textContent=(d.haBase?'Address: '+d.haBase:'No address yet')+(d.haToken?' · token saved':'');$('hu').placeholder=d.haBase||'http://homeassistant.local:8123';
fill($('cals'),d.cals.map(function(x,i){return h('div.card2',{},h('b',{},x),h('div.row',{},small('Remove',function(){send('/api/cal/remove',{i:i})},true)))}));
fill($('phl'),((d.bg||{}).files||[]).filter(function(f){return !f.video}).map(function(f){return h('div.card2',{},h('b',{style:'overflow-wrap:anywhere'},f.name),h('div.row',{},small('Delete',function(){if(confirm('Delete '+f.name+' from the TV?'))send('/api/bg/delete',{name:f.name})},true)))}));
fill($('aerial'),d.aerial.map(function(u){return h('div.card2',{},h('b',{},u.replace(/^(https?:\/\/[^\/]+).*$/,'$1')),h('div.row',{},small('Remove',function(){send('/api/aerial/remove',{url:u})},true)))}))}).catch(cannot)}
history.replaceState({n:0},'');poll();
