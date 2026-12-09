const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const vm = require('node:vm');

const root = path.resolve(__dirname, '..');
const brand = fs.readFileSync(path.join(root, 'branding.go'), 'utf8');
const version = (brand.match(/appVersion\s*=\s*"([^"]+)"/) || [])[1];
if (!version) throw new Error('missing appVersion in branding.go');
const html = fs.readFileSync(path.join(root, 'ui.go'), 'utf8')
  .replaceAll('__APP_NAME_EN__','TailscaleZH').replaceAll('__APP_NAME__','Tailscale中文版')
  .replaceAll('__APP_VERSION_JSON__',JSON.stringify(version)).replaceAll('__APP_VERSION__',version)
  .replaceAll('__GITHUB_URL__','https://github.com/zougsh/TailscaleZH')
  .replaceAll('__LOGIN_SERVER_JSON__',JSON.stringify('https://headscale.example.com:8443'));
const script = html.match(/<script>([\s\S]*?)<\/script>/)[1];
const source = script.replace(/showTab\('nodes'\);\s*$/, '');
const status = () => ({version:'1', backend:'Running', server:'https://headscale.example.com:8443', self:{host:'self', ip:'100.64.0.1'}, peers:[
  {host:'exit-a', ip:'100.64.0.2', exit:true, exitOpt:true},
  {host:'node-b', ip:'100.64.0.3', exitOpt:true}
]});
const deferred = () => {let resolve; const promise = new Promise(r => {resolve=r;}); return {promise, resolve};};
const tick = () => new Promise(resolve => setImmediate(resolve));

function setup() {
  const elements = new Map();
  let notices = [];
  function element() {
    let markup='';
    const children=new Map();
    const el={textContent:'', value:'', checked:false, disabled:false, style:{}, events:{},
      classList:{toggle(){},add(){},remove(){}},
      addEventListener(name,fn){this.events[name]=fn;},
      appendChild(){}, remove(){},
      querySelector(selector){if(!children.has(selector)) children.set(selector,element()); return children.get(selector);},
      parentNode:{insertBefore(node){notices.push(node);}}
    };
    Object.defineProperty(el,'innerHTML',{get:()=>markup,set:value=>{
      for(const match of markup.matchAll(/\bid="([^"]+)"/g)) elements.delete('#'+match[1]);
      markup=value;
      if(el===elements.get('#content')) {
        for(const id of ['swDNS','swLAN','swAutostart','exitNetwork','exitRaw','pingTarget','pingBtn','pingOut','exitSel','exitApply','registerKey','registerBrowser','registerSubmit','registerInfo','registerServer','actualServer','registerRefresh','logoutButton','logoutConfirm','logoutCancel','logoutRisk']) elements.delete('#'+id);
      }
      for(const match of value.matchAll(/<(input|select|button|div|span)\b([^>]*\bid="([^"]+)"[^>]*)>/g)) {
        const node=element(); node.disabled=/\bdisabled\b/.test(match[2]); elements.set('#'+match[3],node);
        if(match[1]==='input') node.value=(match[2].match(/\bvalue="([^"]*)"/)||['',''])[1];
        if(match[1]==='select') {
          const rest=value.slice(match.index).match(/^[\s\S]*?<\/select>/)[0];
          const options=[...rest.matchAll(/<option value="([^"]*)"([^>]*)>/g)];
          node.value=(options.find(o=>/\bselected\b/.test(o[2]))||options[0]||['',''])[1];
        }
      }
    }});
    return el;
  }
  for(const id of ['content','hdr','cbDot','cbState','cbMeta','cbBtn','svcState','svcStart','svcStop','toastHost']) elements.set('#'+id,element());
  elements.set('.tabs',element());
  const tabs=['nodes','net','prefs','register','help'].map(tab=>Object.assign(element(),{dataset:{tab}}));
  let now=0, timerID=0;
  const timers=new Map(), documentEvents={};
  const document={hidden:false,querySelector:s=>elements.get(s)||null,querySelectorAll:()=>tabs,createElement:element,
    addEventListener(name,fn){documentEvents[name]=fn;}};
  const ctx=vm.createContext({console, URL, AbortController, TextEncoder, Date:class extends Date{static now(){return now;}},document,
    window:{},setTimeout(fn,delay){const id=++timerID;timers.set(id,{fn,at:now+delay});return id;},clearTimeout(id){timers.delete(id);},requestAnimationFrame(){},fetch(){throw Error('真实网络访问已禁用');}});
  vm.runInContext(source,ctx);
  ctx.notices=[];
  vm.runInContext('toast=(...args)=>notices.push(args)',ctx);
  const calls=[];
  ctx.mock=async op=>{
    calls.push(op);
    if(op==='status') return {ok:true,status:status()};
    if(op==='svcstatus') return {ok:true,service:{state:'running',installed:true,running:true}};
    if(op==='prefs') return {ok:true,pref:{acceptDns:true,allowLanAccess:false}};
    if(op==='autostart') return {ok:true,autostart:{enabled:false}};
    return {ok:true,text:''};
  };
  vm.runInContext('api=(...args)=>mock(...args)',ctx);
  return {ctx,e:elements,calls,tabs,loginNotices:()=>notices,run:s=>vm.runInContext(s,ctx),
    async advance(ms){const end=now+ms;for(;;){const next=[...timers].filter(([,t])=>t.at<=end).sort((a,b)=>a[1].at-b[1].at)[0];if(!next)break;now=next[1].at;timers.delete(next[0]);next[1].fn();await tick();}now=end;await tick();},
    async hidden(value){document.hidden=value;documentEvents.visibilitychange?.();await tick();},timers};
}

test('完整内嵌脚本语法与高清logo引用',()=>{
  new vm.Script(script);
  assert.match(html,/src="\/assets\/logo.png"/);
  assert.doesNotMatch(html,/const ICON=/);
  assert.match(html,/<title>tailscale中文版<\/title>/);
  assert.match(html,new RegExp('<h1>[^\\n]*\\|[^\\n]*Tailscale Ver '+version.replaceAll('.','\\.')+'<\\/h1>'));
  assert.match(html,/© 2026 1TaxChina · MIT · 非 Tailscale 官方客户端/);
  assert.doesNotMatch(html,/Tailscale 中文管理|调用系统已装的/);
  const png=fs.readFileSync(path.join(root,'assets','logo256.png'));
  assert.equal(png.readUInt32BE(16),256); assert.equal(png.readUInt32BE(20),256);
});

test('五个tabs和静态/动态按钮、偏好开关都有tips',async()=>{
  const x=setup();
  assert.equal((html.match(/class="tab(?: active)?"[^>]*title=/g)||[]).length,5);
  for(const tag of html.matchAll(/<button\b[^>]*>/g)) assert.match(tag[0],/title=/);
  await x.ctx.showTab('prefs'); await tick();
  for(const id of ['swDNS','swLAN','swAutostart']) assert.match(x.e.get('#content').innerHTML,new RegExp('id="'+id+'"[^>]*title='));
});

test('使用说明独立显示依赖、运行关系和双版本，失败仍可阅读',async()=>{
  const x=setup(); await x.ctx.showTab('help');
  let h=x.e.get('#content').innerHTML;
  for(const text of ['安装依赖','运行关系','使用顺序','v'+version,'Tailscale 后台','v1','未捆绑官方核心组件','运行不依赖官方托盘 App','需要 CLI']) assert.ok(h.includes(text),text);
  assert.equal(x.e.get('#hdr').textContent,'依赖 tailscale：Ver 1');
  assert.ok(!x.calls.some(op=>['connect','disconnect','prefsset','svcstart','svcstop'].includes(op)));
  x.ctx.mock=async()=>({ok:false,error:'unavailable'}); await x.ctx.showTab('help');
  h=x.e.get('#content').innerHTML; assert.match(h,/读取失败或未安装/); assert.match(h,/安装依赖/);
  assert.equal(x.e.get('#hdr').textContent,'依赖 tailscale：Ver 读取失败');
});

test('使用说明慢回包不会覆盖新页面',async()=>{
  const x=setup(),d=deferred();const original=x.ctx.mock;
  x.ctx.mock=op=>op==='status'?d.promise:original(op);
  const pending=x.ctx.showTab('help');await x.ctx.showTab('net');const current=x.e.get('#content').innerHTML;
  d.resolve({ok:true,status:status()});await pending;assert.equal(x.e.get('#content').innerHTML,current);
});

test('版权GitHub项目链接经默认浏览器桥打开',()=>{
  assert.match(html,/href="https:\/\/github.com\/zougsh\/TailscaleZH"[^>]*target="_blank"[^>]*rel="noopener noreferrer"/);
  assert.doesNotMatch(html,/仓库待发布/);
  const x=setup();let opened,prevented=false;
  assert.equal(x.ctx.openProjectLink({preventDefault(){}},'https://github.com/zougsh/TailscaleZH'),true);
  x.ctx.window.openExternal=url=>{opened=url;return Promise.resolve();};
  assert.equal(x.ctx.openProjectLink({preventDefault(){prevented=true;}},'https://github.com/zougsh/TailscaleZH'),false);
  assert.equal(opened,'https://github.com/zougsh/TailscaleZH');assert.equal(prevented,true);
});

test('直连、DERP非零退出、秒单位和peer-relay均识别',()=>{
  const {ctx}=setup();
  assert.match(ctx.friendlyPing('pong from node (100.64.0.2) via 1.2.3.4:22 in 12ms',''),/12 ms.*点对点直连/s);
  assert.match(ctx.friendlyPing('', 'pong from node (100.64.0.2) via DERP(hkg) in 1.2s\ndirect connection not established'),/1200 ms.*经中继.*未打洞成功/s);
  assert.match(ctx.friendlyPing('pong from node (100.64.0.2) via peer-relay(1234) in 12ms',''),/经中继转发/);
  assert.doesNotMatch(ctx.friendlyPing('pong from node (100.64.0.2) via peer-relay(1234) in 12ms',''),/点对点直连/);
  assert.match(ctx.friendlyPing('pong from node (100.64.0.2) via DERP(hkg) in 100ms\npong from node (100.64.0.2) via 1.2.3.4:22 in 12ms',''),/12 ms/);
  assert.match(ctx.friendlyPing('pong from node (100.64.0.2) via DERP(hkg) in 1ms\npong from node (100.64.0.2) via 1.2.3.4:22 in 12ms',''),/点对点直连/);
  assert.match(ctx.friendlyPing('ping "100.64.0.2" timed out','exit status 1'),/无法连通/);
  assert.equal(ctx.friendlyPing('unrecognized output',''),null);
});

test('节点及诊断输出HTML转义；缺少体检字段为未知',()=>{
  const {ctx}=setup(); const s=status();s.peers[0].host='<img src=x onerror=alert(1)>';
  assert.doesNotMatch(ctx.renderNodes(s),/<img/);
  assert.match(ctx.renderNodes(s),/&lt;img/);
  assert.match(ctx.friendlyPing('pong from <script> (100.64.0.2) via DERP(hkg) in 12ms',''),/&lt;script&gt;/);
  assert.equal((ctx.friendlyNetcheck('').match(/未知/g)||[]).length,3);
  assert.equal((ctx.friendlyNetcheck(undefined).match(/未知/g)||[]).length,3);
  assert.doesNotMatch(ctx.connBadge('可直连'),/✔ 可直连/);
  assert.match(ctx.connBadge('可直连'),/待检测/);
});

test('状态失败清除缓存和绿灯，重试按钮只读状态',async()=>{
  const x=setup(); await x.ctx.loadHeader();
  assert.equal(x.e.get('#cbDot').className,'bigdot on');
  x.ctx.mock=async op=>{x.calls.push(op);return {ok:false,error:'offline'};};
  await x.ctx.loadHeader();
  assert.equal(x.run('statusCache'),null);
  assert.equal(x.e.get('#cbDot').className,'bigdot off');
  assert.equal(x.e.get('#cbBtn').textContent,'重试状态');
  x.calls.length=0; await x.ctx.toggleConn();
  assert.ok(x.calls.includes('status'));
  assert.ok(!x.calls.some(op=>['connect','disconnect'].includes(op)));
});

test('无其他节点(peers:null)仍可显示本机和禁用ping',async()=>{
  const x=setup(); x.ctx.mock=async op=>op==='status'?{ok:true,status:{...status(),peers:null}}:{ok:true};
  await x.ctx.showTab('nodes');assert.match(x.e.get('#subContent').innerHTML,/共 1 个节点/);
  await x.ctx.showTab('ping');assert.equal(x.e.get('#pingBtn').disabled,true);
  assert.match(x.e.get('#subContent').innerHTML,/暂无可测试节点/);
});

test('慢页异步结果不能覆盖新页',async()=>{
  const x=setup(), d=deferred(); const original=x.ctx.mock;
  x.ctx.mock=op=>op==='netcheck'?d.promise:original(op);
  const pending=x.ctx.showTab('net');await x.ctx.showTab('ping');
  const current=x.e.get('#content').innerHTML;d.resolve({ok:true,text:'Report: * UDP: true'});await pending;
  assert.equal(x.e.get('#content').innerHTML,current);
});

test('旧status回包不能覆盖最新连接状态',async()=>{
  const x=setup(), d=deferred(); let first=true;const original=x.ctx.mock;
  x.ctx.mock=op=>op==='status'&&first?(first=false,d.promise):original(op);
  const old=x.ctx.loadHeader();await x.ctx.loadHeader();d.resolve({ok:true,status:{...status(),backend:'Stopped'}});await old;
  assert.equal(x.run('statusCache.backend'),'Running');
});

test('当前出口预选，即使不再宣告exitOpt也保留当前值',async()=>{
  const x=setup();await x.ctx.showTab('exit');
  assert.equal(x.e.get('#exitSel').value,'100.64.0.2');
  const original=x.ctx.mock;x.ctx.mock=op=>op==='status'?{ok:true,status:{...status(),peers:[{host:'current',ip:'100.64.0.9',exit:true,exitOpt:false}]}}:original(op);
  await x.ctx.showTab('exit');assert.equal(x.e.get('#exitSel').value,'100.64.0.9');
});

test('prefs加载期间禁用，离页回包不操作新页且不抛异常',async()=>{
  const x=setup(),d=deferred();const original=x.ctx.mock;
  x.ctx.mock=op=>op==='prefs'?d.promise:original(op);
  await x.ctx.showTab('prefs');assert.equal(x.e.get('#swDNS').disabled,true);
  await x.ctx.showTab('ping');d.resolve({ok:true,pref:{acceptDns:true,allowLanAccess:false}});await tick();
  assert.equal(x.e.has('#swDNS'),false);
});

test('prefs失败保持禁用，写入失败回弹，不触发真实API',async()=>{
  const x=setup();await x.ctx.showTab('prefs');await tick();
  const sw=x.e.get('#swDNS');assert.equal(sw.checked,true);assert.equal(sw.disabled,false);
  x.ctx.mock=async()=>({ok:false,error:'write failed'});sw.checked=false;await sw.events.change();
  assert.equal(sw.checked,true);assert.equal(sw.disabled,false);
  await x.ctx.showTab('prefs');await tick();assert.equal(x.e.get('#swDNS').disabled,true);
});

test('出口切换结束不会强跳回出口页',async()=>{
  const x=setup();await x.ctx.showTab('exit');const d=deferred(),original=x.ctx.mock;
  x.ctx.mock=op=>op==='exitset'?d.promise:original(op);
  const pending=x.ctx.doExit();assert.equal(x.e.get('#exitSel').disabled,true);
  await x.ctx.showTab('ping');d.resolve({ok:true});await pending;
  assert.equal(x.run('curTab'),'nodes');assert.ok(x.e.has('#pingBtn'));
});

test('连接请求中旧状态回包不能重新启用按钮；避免重复提交',async()=>{
  const x=setup();await x.ctx.loadHeader();const d=deferred(),original=x.ctx.mock;
  let count=0;x.ctx.mock=op=>op==='disconnect'?(count++,d.promise):original(op);
  const pending=x.ctx.toggleConn();await x.ctx.loadHeader();assert.equal(x.e.get('#cbBtn').disabled,true);
  await x.ctx.toggleConn();assert.equal(count,1);d.resolve({ok:true});await pending;
});

test('服务状态回包乱序与过渡态不会误启用服务按钮',async()=>{
  const x=setup(),d=deferred();let first=true;const original=x.ctx.mock;
  x.ctx.mock=op=>op==='svcstatus'&&first?(first=false,d.promise):original(op);
  x.ctx.refreshSvc();x.ctx.refreshSvc();await tick();
  d.resolve({ok:true,service:{state:'stopped',installed:true,running:false}});await tick();
  assert.equal(x.e.get('#svcState').textContent,'运行中');assert.equal(x.e.get('#svcStart').disabled,true);
  x.ctx.mock=async()=>({ok:true,service:{state:'starting',installed:true,running:false}});
  x.ctx.refreshSvc();await tick();assert.equal(x.e.get('#svcStart').disabled,true);assert.equal(x.e.get('#svcStop').disabled,true);
});

test('prefs读取失败不提供假默认值或启用开关',async()=>{
  const x=setup();const original=x.ctx.mock;x.ctx.mock=op=>op==='prefs'?Promise.resolve({ok:false,error:'read failed'}):original(op);
  await x.ctx.showTab('prefs');await tick();assert.equal(x.e.get('#swDNS').disabled,true);assert.equal(x.e.get('#swLAN').disabled,true);
  assert.ok(x.ctx.notices.some(args=>args[0].includes('读取偏好失败')));
});

test('不可解析ping保留转义后的原始输出以供排错',async()=>{
  const x=setup();await x.ctx.showTab('ping');x.ctx.mock=async()=>({ok:true,text:'new <format>'});
  await x.ctx.doPing();assert.match(x.e.get('#pingOut').innerHTML,/查看原始测试输出/);assert.match(x.e.get('#pingOut').innerHTML,/new &lt;format&gt;/);
});

test('自启动位于LAN下，有可访问名称和简短作用域说明',async()=>{
  const x=setup();await x.ctx.showTab('prefs');await tick();const h=x.e.get('#content').innerHTML;
  assert.match(h,/id="swAutostart"[^>]*title="[^"]+"[^>]*aria-label="开机自启动"/);
  assert.ok(h.indexOf('id="swAutostart"')>h.indexOf('id="swLAN"'));
  for(const text of ['当前用户登录后','托盘','不改变网络连接','任务管理器','启动应用']) assert.ok(h.includes(text),text);
  assert.equal(x.e.get('#swAutostart').checked,false);assert.equal(x.e.get('#swAutostart').disabled,false);
});

test('状态或出口列表慢请求不阻塞自启动，网络回包不重建本地开关',async()=>{
  for(const slow of ['status','exitlist']){
    const x=setup(),d=deferred(),original=x.ctx.mock;
    x.ctx.mock=op=>op===slow?d.promise:original(op);
    await x.ctx.showTab('prefs');await tick();const sw=x.e.get('#swAutostart');
    assert.ok(sw,slow);assert.equal(sw.disabled,false,slow);
    x.ctx.mock=(op,arg)=>op==='autostartset'?Promise.resolve({ok:true,autostart:{enabled:arg==='1'}}):op===slow?d.promise:original(op);
    sw.checked=true;await sw.events.change();assert.equal(sw.checked,true);
    d.resolve(slow==='status'?{ok:true,status:status()}:{ok:false,error:'list unavailable'});await tick();
    assert.equal(x.e.get('#swAutostart'),sw);assert.equal(sw.checked,true);assert.equal(sw.disabled,false);
    assert.ok(x.e.has('#swLAN'));
  }
});

test('状态失败局部报错，prefs不可读仍能独立设置自启动',async()=>{
  const x=setup(),calls=[],original=x.ctx.mock;
  x.ctx.mock=(op,arg)=>{
    calls.push([op,arg]);
    if(op==='status'||op==='prefs')return Promise.resolve({ok:false,error:'offline'});
    if(op==='autostartset')return Promise.resolve({ok:true,autostart:{enabled:true}});
    return original(op);
  };
  await x.ctx.showTab('prefs');await tick();
  assert.equal(x.e.get('#swDNS').disabled,true);assert.equal(x.e.get('#swLAN').disabled,true);
  assert.ok(!calls.some(([op])=>op==='exitlist'));
  const sw=x.e.get('#swAutostart');assert.equal(sw.disabled,false);sw.checked=true;await sw.events.change();
  assert.equal(sw.checked,true);assert.ok(calls.some(([op,arg])=>op==='autostartset'&&arg==='1'));
});

test('prefs慢或失败不阻塞自启动，读取成功前禁用且严格验证enabled布尔值',async()=>{
  const x=setup(),prefs=deferred(),autostart=deferred(),original=x.ctx.mock;
  x.ctx.mock=op=>op==='prefs'?prefs.promise:op==='autostart'?autostart.promise:original(op);
  await x.ctx.showTab('prefs');const sw=x.e.get('#swAutostart');assert.equal(sw.disabled,true);
  autostart.resolve({ok:true,autostart:{enabled:true}});await tick();
  assert.equal(sw.checked,true);assert.equal(sw.disabled,false);assert.equal(x.e.get('#swDNS').disabled,true);
  prefs.resolve({ok:false,error:'prefs failed'});await tick();assert.equal(sw.disabled,false);
  for(const result of [{ok:false,error:'read failed'},{ok:true},{ok:true,autostart:{enabled:'false'}}]){
    const y=setup(),original=y.ctx.mock;y.ctx.mock=op=>op==='autostart'?Promise.resolve(result):original(op);
    await y.ctx.showTab('prefs');await tick();assert.equal(y.e.get('#swAutostart').disabled,true);
    assert.ok(y.ctx.notices.some(args=>args[0].includes('读取开机自启动失败')));
  }
});

test('自启动写入防重复，失败回弹，成功使用返回真实状态，参数为1或0',async()=>{
  for(const result of [{ok:false,error:'write failed'},{ok:true},{ok:true,autostart:{enabled:'true'}},{ok:true,autostart:{enabled:false}},{ok:true,autostart:{enabled:true}}]){
    const x=setup();await x.ctx.showTab('prefs');await tick();const sw=x.e.get('#swAutostart'),d=deferred(),calls=[];
    x.ctx.mock=(op,arg)=>{calls.push([op,arg]);return d.promise;};sw.checked=true;const pending=sw.events.change();
    assert.equal(sw.disabled,true);await sw.events.change();assert.deepEqual(calls,[['autostartset','1']]);
    d.resolve(result);await pending;assert.equal(sw.disabled,false);
    const valid=result.ok&&typeof result.autostart?.enabled==='boolean';
    assert.equal(sw.checked,valid?result.autostart.enabled:false);
    assert.equal(x.ctx.notices.at(-1)[1],valid?'ok':'err');
    if(valid)assert.match(x.ctx.notices.at(-1)[0],result.autostart.enabled?/已开启/:/已关闭/);
  }
  const x=setup(),original=x.ctx.mock;x.ctx.mock=op=>op==='autostart'?Promise.resolve({ok:true,autostart:{enabled:true}}):original(op);
  await x.ctx.showTab('prefs');await tick();let arg;
  x.ctx.mock=async(op,value)=>{assert.equal(op,'autostartset');arg=value;return {ok:true,autostart:{enabled:false}};};
  const sw=x.e.get('#swAutostart');sw.checked=false;await sw.events.change();assert.equal(arg,'0');assert.equal(sw.checked,false);
});

test('自启动离页旧读取和写入回包不回填、不通知、不操作新DOM',async()=>{
  for(const phase of ['read','write']){
    const x=setup(),d=deferred(),original=x.ctx.mock;let old;
    if(phase==='read')x.ctx.mock=op=>op==='autostart'?d.promise:original(op);
    await x.ctx.showTab('prefs');await tick();old=x.e.get('#swAutostart');assert.ok(old);
    let pending;
    if(phase==='write'){
      x.ctx.mock=op=>op==='autostartset'?d.promise:original(op);old.checked=true;pending=old.events.change();
    }
    await x.ctx.showTab('ping');x.ctx.mock=original;await x.ctx.showTab('prefs');await tick();
    const current=x.e.get('#swAutostart'),count=x.ctx.notices.length;
    assert.notEqual(current,old);assert.equal(current.checked,false);assert.equal(current.disabled,false);
    d.resolve({ok:true,autostart:{enabled:true}});if(pending)await pending;await tick();
    assert.equal(current.checked,false);assert.equal(current.disabled,false);assert.equal(x.ctx.notices.length,count);
    if(phase==='read'){assert.equal(old.disabled,true);assert.equal(old.checked,false);}
    else {assert.equal(old.disabled,true);const count=x.calls.length;await old.events.change();assert.equal(x.calls.length,count);}
  }
});

test('API仅变更操作POST，参数编码并保留空出口',async()=>{
  const x=setup();vm.runInContext(source.match(/async function api\(op,arg\)\{[\s\S]*?\n\}/)[0],x.ctx);
  const calls=[];x.ctx.fetch=async(url,options)=>{calls.push({url,method:options.method});return {ok:true,json:async()=>({ok:true})};};
  for(const op of ['connect','disconnect','exitset','prefsset','svcstart','svcstop','svcrestart']) await x.ctx.api(op,op==='exitset'?'':'dns=1');
  await x.ctx.api('autostartset','1');await x.ctx.api('autostartset','0');
  await x.ctx.api('status');await x.ctx.api('ping','100.64.0.2');await x.ctx.api('autostart');
  assert.ok(calls.slice(0,9).every(c=>c.method==='POST'));
  assert.ok(calls.slice(9).every(c=>c.method==='GET'));
  assert.equal(calls[7].url,'/api/autostartset?arg=1');assert.equal(calls[8].url,'/api/autostartset?arg=0');
  assert.equal(calls.at(-1).url,'/api/autostart');
  assert.equal(calls[2].url,'/api/exitset');assert.match(calls[3].url,/dns%3D1/);
});

async function registrationSetup(backend='NeedsLogin', authURL, subtab='authkey') {
  const x=setup(),original=x.ctx.mock;
  x.ctx.mock=op=>{if(op==='status'){x.calls.push(op);return Promise.resolve({ok:true,status:{...status(),backend,authURL}});}return original(op);};
  await x.ctx.showTab('register');
  if(subtab) await x.ctx.switchSubTab('register',subtab);
  return x;
}
function response(registration){return {ok:true,json:async()=>({ok:true,registration:{server:status().server,...registration}})};}

test('注册页只读状态、password接入码与精确官方普通链接',async()=>{
  const x=await registrationSetup(),h=x.e.get('#content').innerHTML;
  assert.match(h,/当前状态/);assert.match(h,/headscale.example.com:8443/);assert.match(x.e.get('#registerInfo').innerHTML,/未登录/);
  assert.match(h,/<input[^>]*type="password"[^>]*maxlength="2048"/);
  assert.match(h,/href="https:\/\/login.tailscale.com\/start"/);
  assert.doesNotMatch(h,/href="https:\/\/tailscale.com\/download\/windows"/);
  assert.match(x.ctx.renderHelp(status()),/href="https:\/\/tailscale.com\/download\/windows"/);
  assert.doesNotMatch(h,/adminURL|API key|Headscale 管理/);
  assert.deepEqual(x.calls.filter(op=>op==='register'||op==='connect'),[]);
  let opened; x.ctx.window.openExternal=url=>{opened=url;};
  for(const url of ['https://login.tailscale.com/start','https://tailscale.com/download/windows']){
    assert.equal(x.ctx.openRegistrationLink({preventDefault(){}},url),false);assert.equal(opened,url);
  }
  opened=null;x.ctx.openRegistrationLink({preventDefault(){}},'https://tailscale.com/evil');assert.equal(opened,null);
});

test('注册key只入同源POST JSON body，提交清空且共用锁防双击',async()=>{
  const x=await registrationSetup(),d=deferred(),calls=[];
  x.ctx.fetch=(url,options)=>{calls.push({url,options});return d.promise;};
  x.e.get('#registerKey').value='secret<&?';const pending=x.ctx.registerMachine(true);
  assert.equal(x.e.get('#registerKey').value,'');assert.equal(x.run('connBusy'),true);
  await x.ctx.registerMachine(true);await x.ctx.toggleConn();assert.equal(calls.length,1);
  const {url,options}=calls[0];assert.equal(url,'/api/register');assert.equal(options.method,'POST');assert.equal(options.cache,'no-store');
  assert.equal(options.credentials,'same-origin');assert.equal(options.headers['Content-Type'],'application/json');assert.deepEqual(JSON.parse(options.body),{key:'secret<&?',server:'https://headscale.example.com:8443'});assert.ok(options.signal);
  assert.doesNotMatch(x.e.get('#content').innerHTML, /secret/);assert.doesNotMatch(JSON.stringify(x.ctx.notices), /secret/);
  d.resolve(response({backend:'NeedsLogin',authURL:'https://headscale.example.com:8443/register/a'}));await pending;
  assert.equal(x.run('connBusy'),false);assert.equal(x.e.get('#registerSubmit').disabled,false);
  assert.doesNotMatch(source,/localStorage|sessionStorage/);
});

test('超长及4KiB编码body不提交，Running Stopped审批态不重新注册',async()=>{
  for(const key of ['x'.repeat(2049),'中'.repeat(2048)]){
    const x=await registrationSetup();let calls=0;x.ctx.fetch=()=>{calls++;throw Error('不应提交');};
    x.e.get('#registerKey').value=key;await x.ctx.registerMachine(true);assert.equal(calls,0);assert.equal(x.run('connBusy'),false);
  }
  for(const backend of ['Running','Stopped','NeedsMachineAuth']){
    const x=await registrationSetup(backend);let calls=0;x.ctx.fetch=()=>{calls++;};await x.ctx.registerMachine(false);assert.equal(calls,0);
    assert.equal(x.e.get('#registerSubmit').disabled,true);if(backend==='NeedsMachineAuth')assert.match(x.e.get('#content').innerHTML,/审批/);
  }
});

test('NeedsLogin连接直接去注册；connect结构化认证引导，绝不猜text URL',async()=>{
  const x=await registrationSetup();await x.ctx.showTab('nodes');x.calls.length=0;await x.ctx.toggleConn();
  assert.equal(x.run('curTab'),'register');assert.ok(!x.calls.includes('connect'));
  const y=await registrationSetup('Stopped'),original=y.ctx.mock;
  y.ctx.mock=op=>op==='connect'?Promise.resolve({ok:false,status:{backend:'NeedsLogin'},text:'https://evil.example/'}):original(op);
  await y.ctx.toggleConn();assert.equal(y.run('curTab'),'register');assert.equal(y.loginNotices().length,0);assert.equal(y.run('connBusy'),false);
  assert.doesNotMatch(source,/r\.text\.match/);
});

test('结构化认证URL严格原始host校验，不使用任意text且Running清除旧提示',async()=>{
  for(const url of ['https://headscale.example.com:8443/register/a','https://login.tailscale.com/a/node','https://headscale.example.com:443/a','https://HEADSCALE.example.com:8443/a','https://login.tailscale.com:443/a','https://u:p@headscale.example.com:8443/a','https://evil.example/a','https://headscale.example.com:8443\\@evil.example/a']){
    const x=await registrationSetup('NeedsLogin',url),valid=['https://headscale.example.com:8443/register/a','https://login.tailscale.com/a/node'].includes(url);
    assert.equal(x.e.get('#registerInfo').innerHTML.includes('打开登录页'),valid,url);
    let opened;x.ctx.window.openExternal=u=>{opened=u;};x.ctx.openRegistrationLink({preventDefault(){}},url);assert.equal(opened,valid?url:undefined);
    const original=x.ctx.mock;x.ctx.mock=op=>op==='status'?Promise.resolve({ok:true,status:status()}):original(op);
    await x.ctx.loadHeader();assert.doesNotMatch(x.e.get('#registerInfo').innerHTML,/打开登录页/);
  }
});

test('注册30秒超时和离页隐藏立即取消、恢复锁，迟到结果不得回填',async()=>{
  for(const action of ['timeout','leave','hidden']){
    const x=await registrationSetup(),d=deferred();let signal;
    x.ctx.fetch=(url,o)=>{signal=o.signal;return d.promise;};const pending=x.ctx.registerMachine(false);
    if(action==='timeout')await x.advance(30000);else if(action==='leave')await x.ctx.showTab('net');else await x.hidden(true);
    assert.equal(signal.aborted,true,action);assert.equal(x.run('connBusy'),false,action);
    d.resolve(response({backend:'Running',authURL:'https://login.tailscale.com/late'}));await pending;
    assert.notEqual(x.run('statusCache.backend'),'Running');
    assert.equal(x.e.get('#cbBtn').disabled,false);
    if(action==='hidden'){await x.hidden(false);assert.equal(x.run('connBusy'),false);}
  }
});

test('注册失败HTTP409或JSON异常都恢复状态且不显示可能回显key的错误',async()=>{
  for(const fetch of [async()=>({ok:false,status:409}),async()=>({ok:true,json:async()=>{throw Error('secret');}}),async()=>({ok:true,json:async()=>({ok:false,error:'secret'})})]){
    const x=await registrationSetup();x.ctx.fetch=fetch;x.e.get('#registerKey').value='secret';await x.ctx.registerMachine(true);
    assert.equal(x.run('connBusy'),false);assert.equal(x.e.get('#cbBtn').disabled,false);assert.doesNotMatch(x.e.get('#registerInfo').innerHTML,/secret/);
  }
});

test('临时文件清理失败仅白名单固定提示，恶意错误包含key也不回显',async()=>{
  const warning='接入码临时文件清理失败，请检查临时目录中的 tailscalezh-auth 文件。';
  for(const phrase of ['接入码临时文件清理失败','接入码临时文件写入失败且清理失败','接入码临时文件写入失败',null]){
    const x=await registrationSetup(),key='secret-key-do-not-echo';
    const error=phrase===null?{message:'接入码临时文件清理失败'}:key+' <img src=x onerror=alert(1)> '+phrase+' '+key;
    x.ctx.fetch=async()=>({ok:true,json:async()=>({ok:false,error})});
    x.e.get('#registerKey').value=key;await x.ctx.registerMachine(true);
    const info=x.e.get('#registerInfo').innerHTML;
    const allowed=phrase==='接入码临时文件清理失败'||phrase==='接入码临时文件写入失败且清理失败';
    assert.ok(info.includes(allowed?warning:'注册请求失败，请刷新状态后重试。'));
    assert.equal(info.includes(warning),allowed);
    assert.doesNotMatch(info,/secret-key-do-not-echo|<img/);
    assert.doesNotMatch(JSON.stringify(x.ctx.notices),/secret-key-do-not-echo/);
    assert.equal(x.run('connBusy'),false);assert.equal(x.e.get('#registerKey').value,'');
  }
});

test('等待登录/审批轮询只在注册tab可见，成功离页隐藏及2分钟停止，返回只读',async()=>{
  for(const action of ['success','leave','hidden','timeout']){
    const x=await registrationSetup();x.ctx.fetch=async()=>response({backend:'NeedsLogin',authURL:'https://login.tailscale.com/a/node'});
    await x.ctx.registerMachine(false);const before=x.calls.filter(op=>op==='status').length;await x.advance(2000);
    assert.ok(x.calls.filter(op=>op==='status').length>before);
    if(action==='success'){const original=x.ctx.mock;x.ctx.mock=op=>op==='status'?Promise.resolve({ok:true,status:status()}):original(op);await x.advance(2000);}
    if(action==='leave')await x.ctx.showTab('net');if(action==='hidden')await x.hidden(true);if(action==='timeout')await x.advance(120000);
    const stopped=x.calls.filter(op=>op==='status').length;await x.advance(120000);assert.equal(x.calls.filter(op=>op==='status').length,stopped,action);
    if(action==='leave')await x.ctx.showTab('register');if(action==='hidden')await x.hidden(false);
    const returned=x.calls.filter(op=>op==='status').length;await x.advance(10000);assert.equal(x.calls.filter(op=>op==='status').length,returned,action);
  }
});

test('新状态已确认注册后在途旧注册不得倒退，顶部状态同步',async()=>{
  const x=await registrationSetup(),d=deferred(),original=x.ctx.mock;
  x.ctx.fetch=()=>d.promise;const pending=x.ctx.registerMachine(false);
  x.ctx.mock=op=>op==='status'?Promise.resolve({ok:true,status:status()}):original(op);
  await x.ctx.loadHeader();d.resolve(response({backend:'NeedsLogin',authURL:'https://login.tailscale.com/old'}));await pending;
  assert.equal(x.run('statusCache.backend'),'Running');assert.equal(x.run('connBusy'),false);
  assert.doesNotMatch(x.e.get('#registerInfo').innerHTML,/打开登录页/);assert.equal(x.e.get('#cbBtn').textContent,'断开连接');
  const y=await registrationSetup();y.ctx.fetch=async()=>response({backend:'Running'});await y.ctx.registerMachine(false);
  assert.equal(y.e.get('#cbBtn').textContent,'断开连接');assert.equal(y.e.get('#cbDot').className,'bigdot on');
});


test('离页和隐藏使在途轮询失效，旧注册不得覆盖新一代',async()=>{
  const x=await registrationSetup();const first=deferred();let n=0;
  x.ctx.fetch=()=>++n===1?first.promise:Promise.resolve(response({backend:'NeedsMachineAuth'}));
  const old=x.ctx.registerMachine(false);await x.ctx.showTab('net');await x.ctx.showTab('register');await x.ctx.registerMachine(false);
  first.resolve(response({backend:'Running'}));await old;assert.equal(x.run('statusCache.backend'),'NeedsMachineAuth');
  const poll=deferred(),original=x.ctx.mock;x.ctx.mock=op=>op==='status'?poll.promise:original(op);
  await x.advance(2000);await x.hidden(true);poll.resolve({ok:true,status:status()});await tick();
  assert.equal(x.run('statusCache.backend'),'NeedsMachineAuth');
});

test('目标服务器输入独立于后端实际服务器且离页保留，仅提交JSON目标',async()=>{
  const x=await registrationSetup();
  assert.ok(x.e.has('#registerServer'));assert.match(x.e.get('#actualServer').textContent,/headscale/);
  x.e.get('#registerServer').value='https://target.example:9443';x.ctx.setRegisterServer();
  assert.equal(x.run('statusCache.server'),status().server);
  assert.equal(x.ctx.allowedAuthURL('https://target.example:9443/a'),'');
  await x.ctx.showTab('net');await x.ctx.showTab('register');
  assert.equal(x.e.get('#registerServer').value,'https://target.example:9443');
  let submitted;x.ctx.fetch=async(url,o)=>{submitted={url,body:JSON.parse(o.body)};return response({backend:'NeedsLogin',server:'https://verified.example',authURL:'https://verified.example/a'});};
  await x.ctx.registerMachine(false);
  assert.deepEqual(submitted,{url:'/api/register',body:{key:'',server:'https://target.example:9443'}});
  assert.equal(x.run('statusCache.server'),'https://verified.example');
  assert.equal(x.ctx.allowedAuthURL('https://verified.example/a'),'https://verified.example/a');
  assert.equal(x.ctx.allowedAuthURL('https://headscale.example.com:8443/a'),'');
  assert.match(x.e.get('#actualServer').textContent,/verified.example/);
});

test('后端server未知或格式异常动态链接fail closed，固定官方仍可开',async()=>{
  for(const server of [undefined,'','http://headscale.example.com','https://u:p@headscale.example.com','not-a-url']){
    const x=await registrationSetup(),original=x.ctx.mock;
    x.ctx.mock=op=>op==='status'?Promise.resolve({ok:true,status:{...status(),backend:'NeedsLogin',server,authURL:'https://login.tailscale.com/a/node'}}):original(op);
    await x.ctx.loadHeader();
    assert.equal(x.ctx.allowedAuthURL('https://headscale.example.com:8443/a'),'');
    assert.equal(x.ctx.allowedAuthURL('https://login.tailscale.com/a/node'),'');
    assert.doesNotMatch(x.e.get('#registerInfo').innerHTML,/打开登录页/);
    assert.equal(x.e.get('#logoutButton').disabled,true);
    let opened;x.ctx.window.openExternal=u=>{opened=u;};
    x.ctx.openRegistrationLink({preventDefault(){}},'https://login.tailscale.com/start');assert.equal(opened,'https://login.tailscale.com/start');
    x.ctx.openRegistrationLink({preventDefault(){}},'https://tailscale.com/download/windows');assert.equal(opened,'https://tailscale.com/download/windows');
  }
});

test('registration缺server不继承旧信任，status缺authURL会清旧链接',async()=>{
  const x=await registrationSetup('NeedsLogin','https://headscale.example.com:8443/a');
  x.ctx.fetch=async()=>({ok:true,json:async()=>({ok:true,registration:{backend:'NeedsLogin',authURL:'https://headscale.example.com:8443/b'}})});
  await x.ctx.registerMachine(false);assert.equal(x.ctx.allowedAuthURL('https://headscale.example.com:8443/b'),'');
  assert.doesNotMatch(x.e.get('#registerInfo').innerHTML,/打开登录页/);
  const y=await registrationSetup('NeedsLogin','https://headscale.example.com:8443/a'),original=y.ctx.mock;
  y.ctx.mock=op=>op==='status'?Promise.resolve({ok:true,status:{...status(),backend:'NeedsLogin'}}):original(op);
  await y.ctx.loadHeader();assert.equal(y.run('registerAuthURL'),'');
});

test('退出为独立两步风险确认，目标变化不影响expectedServer且不自动注册',async()=>{
  const x=await registrationSetup('Running'),d=deferred(),calls=[];
  x.e.get('#registerServer').value='https://target.example';x.ctx.setRegisterServer();x.e.get('#registerKey').value='secret';
  x.ctx.fetch=(url,o)=>{calls.push({url,o});return d.promise;};
  await x.ctx.logoutMachine();assert.equal(calls.length,0);
  const risk=x.e.get('#logoutRisk').innerHTML;
  for(const word of ['断网','失效','ephemeral'])assert.ok(risk.includes(word),word);
  const pending=x.ctx.logoutMachine(true);await x.ctx.logoutMachine(true);await x.ctx.registerMachine(false);await x.ctx.toggleConn();
  assert.equal(calls.length,1);assert.equal(calls[0].url,'/api/logout');
  assert.equal(calls[0].o.method,'POST');assert.equal(calls[0].o.credentials,'same-origin');assert.equal(calls[0].o.cache,'no-store');
  assert.equal(calls[0].o.headers['Content-Type'],'application/json');
  assert.deepEqual(JSON.parse(calls[0].o.body),{confirm:true,expectedServer:status().server});
  const original=x.ctx.mock,refresh=deferred();x.ctx.mock=op=>op==='status'?refresh.promise:original(op);
  d.resolve(response({backend:'NeedsLogin'}));await tick();
  assert.equal(x.e.get('#registerKey').value,'');assert.equal(x.run('registerAuthURL'),'');
  assert.equal(x.run('statusCache.peers.length'),0);assert.equal(x.run('statusCache.self.ip'),undefined);
  assert.equal(x.e.get('#registerServer').value,'https://target.example');
  refresh.resolve({ok:true,status:{...status(),backend:'NeedsLogin',peers:[],self:{}}});await pending;
  assert.equal(calls.length,1);assert.ok(!x.calls.includes('connect'));
});

test('NeedsLogin旧网络仍有实际server允许退出，再手动向新目标注册',async()=>{
  const x=await registrationSetup('NeedsLogin','https://headscale.example.com:8443/expired'),calls=[];
  assert.equal(x.e.get('#logoutButton').disabled,false);
  x.e.get('#registerServer').value='https://new.example';x.ctx.setRegisterServer();
  x.ctx.fetch=async(url,o)=>{calls.push({url,body:JSON.parse(o.body)});return response({backend:'NeedsLogin',server:''});};
  await x.ctx.logoutMachine();assert.equal(calls.length,0);await x.ctx.logoutMachine(true);
  assert.equal(calls.length,1);assert.deepEqual(calls[0],{url:'/api/logout',body:{confirm:true,expectedServer:status().server}});
  assert.equal(x.e.get('#registerServer').value,'https://new.example');
});

test('退出取消或实际server变更使确认失效，未知状态禁止退出',async()=>{
  const x=await registrationSetup('Running');let calls=0;x.ctx.fetch=()=>{calls++;throw Error('不应提交');};
  await x.ctx.logoutMachine(true);assert.equal(calls,0);
  await x.ctx.logoutMachine();x.ctx.cancelLogout();await x.ctx.logoutMachine(true);assert.equal(calls,0);
  await x.ctx.logoutMachine();const original=x.ctx.mock;
  x.ctx.mock=op=>op==='status'?Promise.resolve({ok:true,status:{...status(),server:'https://changed.example'}}):original(op);
  await x.ctx.loadHeader();await x.ctx.logoutMachine(true);assert.equal(calls,0);
  const y=await registrationSetup('Unknown');assert.equal(y.e.get('#logoutButton').disabled,true);
});

test('退出后实际server为空仍可按保留目标手动注册，不使用旧动态信任',async()=>{
  const x=await registrationSetup('Running'),original=x.ctx.mock,calls=[];
  x.e.get('#registerServer').value='https://target.example';x.ctx.setRegisterServer();
  x.ctx.mock=op=>op==='status'?Promise.resolve({ok:true,status:{...status(),backend:'NeedsLogin',server:'',self:{},peers:[],authURL:'https://login.tailscale.com/old'}}):original(op);
  x.ctx.fetch=async(url,o)=>{calls.push({url,body:JSON.parse(o.body)});return response({backend:'NeedsLogin',server:''});};
  await x.ctx.logoutMachine();await x.ctx.logoutMachine(true);
  assert.equal(x.e.get('#registerSubmit').disabled,false);assert.equal(x.e.get('#logoutButton').disabled,true);
  assert.equal(x.run('registerAuthURL'),'');assert.equal(x.run('statusCache.peers.length'),0);
  await x.ctx.registerMachine(false);
  assert.deepEqual(calls.map(c=>c.url),['/api/logout','/api/register']);
  assert.deepEqual(calls[1].body,{key:'',server:'https://target.example'});
});

test('退出成功隔离期间发出的慢status，避免旧节点和登录状态复活',async()=>{
  const x=await registrationSetup('Running'),mutation=deferred(),oldStatus=deferred(),original=x.ctx.mock;let count=0;
  x.ctx.fetch=()=>mutation.promise;await x.ctx.logoutMachine();const pending=x.ctx.logoutMachine(true);
  x.ctx.mock=op=>op==='status'?(++count===1?oldStatus.promise:Promise.resolve({ok:true,status:{...status(),backend:'NeedsLogin',self:{},peers:[],server:''}})):original(op);
  const old=x.ctx.loadHeader();mutation.resolve(response({backend:'NeedsLogin'}));await pending;
  oldStatus.resolve({ok:true,status:status()});await old;
  assert.equal(x.run('statusCache.backend'),'NeedsLogin');assert.equal(x.run('statusCache.peers.length'),0);
});

test('失败后顶部连接只读刷新，不调用connect/disconnect',async()=>{
  const x=await registrationSetup('Running');x.ctx.fetch=async()=>({ok:false,status:409});
  await x.ctx.logoutMachine();await x.ctx.logoutMachine(true);x.calls.length=0;
  await x.ctx.toggleConn();
  assert.ok(x.calls.includes('status'));assert.ok(!x.calls.some(op=>['connect','disconnect','register','logout'].includes(op)));
});

test('注册失败或超时禁止直接重发，刷新按钮只GET状态',async()=>{
  for(const timeout of [false,true]){
    const x=await registrationSetup(),d=deferred(),calls=[];x.ctx.fetch=(url,o)=>{calls.push({url,o});return d.promise;};
    const pending=x.ctx.registerMachine(false);
    if(timeout)await x.advance(30000);else d.resolve({ok:false,status:409});
    await tick();assert.equal(x.e.get('#registerSubmit').disabled,true);
    await x.ctx.registerMachine(false);assert.equal(calls.length,1);
    await x.ctx.refreshRegistration();assert.equal(calls.length,1);assert.equal(x.e.get('#registerSubmit').disabled,false);
    d.resolve(response({backend:'Running'}));await pending;
  }
});

test('退出确认离页隐藏即失效，错误与JSON异常不会泄漏key或恢复旧链接',async()=>{
  for(const action of ['leave','hidden']){
    const x=await registrationSetup('Running');await x.ctx.logoutMachine();
    if(action==='leave'){await x.ctx.showTab('net');await x.ctx.showTab('register');}else{await x.hidden(true);await x.hidden(false);}
    let n=0;x.ctx.fetch=()=>{n++;};await x.ctx.logoutMachine(true);assert.equal(n,0);
  }
  for(const fetch of [async()=>({ok:true,json:async()=>{throw Error('secret');}}),async()=>({ok:true,json:async()=>({ok:false,error:'secret <img>'})})]){
    const x=await registrationSetup('Running');x.e.get('#registerKey').value='secret';x.ctx.fetch=fetch;
    await x.ctx.logoutMachine();await x.ctx.logoutMachine(true);
    assert.equal(x.e.get('#registerKey').value,'');assert.equal(x.run('connBusy'),false);
    assert.doesNotMatch(x.e.get('#registerInfo').innerHTML,/secret|<img/);assert.doesNotMatch(JSON.stringify(x.ctx.notices),/secret/);
    assert.equal(x.e.get('#logoutButton').disabled,true);
  }
});

test('离页旧退出响应不能清除新注册状态与节点缓存',async()=>{
  const x=await registrationSetup('Running'),old=deferred(),original=x.ctx.mock;let n=0;
  x.ctx.fetch=()=>++n===1?old.promise:Promise.resolve(response({backend:'Running',server:'https://new.example'}));
  await x.ctx.logoutMachine();const pending=x.ctx.logoutMachine(true);await x.ctx.showTab('net');
  x.ctx.mock=op=>op==='status'?Promise.resolve({ok:true,status:{...status(),backend:'NeedsLogin',server:'https://new.example'}}):original(op);
  await x.ctx.showTab('register');await x.ctx.registerMachine(false);
  old.resolve(response({backend:'NeedsLogin'}));await pending;
  assert.equal(x.run('statusCache.backend'),'Running');assert.equal(x.run('statusCache.server'),'https://new.example');assert.equal(x.run('statusCache.peers.length'),2);
});

test('新status确认服务器已变更时取消旧退出，旧回包不清新节点',async()=>{
  const x=await registrationSetup('Running'),old=deferred(),original=x.ctx.mock;let signal;
  x.ctx.fetch=(url,o)=>{signal=o.signal;return old.promise;};await x.ctx.logoutMachine();const pending=x.ctx.logoutMachine(true);
  x.ctx.mock=op=>op==='status'?Promise.resolve({ok:true,status:{...status(),server:'https://new.example'}}):original(op);
  await x.ctx.loadHeader();old.resolve(response({backend:'NeedsLogin'}));await pending;
  assert.equal(signal.aborted,true);assert.equal(x.run('statusCache.server'),'https://new.example');assert.equal(x.run('statusCache.backend'),'Running');assert.equal(x.run('statusCache.peers.length'),2);
});

test('状态读取失败取消在途注册或退出，迟到结果不得恢复未知状态',async()=>{
  for(const logout of [false,true]){
    const x=await registrationSetup(logout?'Running':'NeedsLogin'),d=deferred(),original=x.ctx.mock;let signal;
    x.ctx.fetch=(url,o)=>{signal=o.signal;return d.promise;};
    if(logout)await x.ctx.logoutMachine();const pending=logout?x.ctx.logoutMachine(true):x.ctx.registerMachine(false);
    x.ctx.mock=op=>op==='status'?Promise.resolve({ok:false,error:'offline'}):original(op);await x.ctx.loadHeader();
    assert.equal(signal.aborted,true);d.resolve(response({backend:'Running'}));await pending;
    assert.equal(x.run('statusCache'),null);assert.equal(x.run('connBusy'),false);assert.equal(x.run('registerAuthURL'),'');
  }
});

test('目标服务器校验与body总大小包含server，输入恶意文本不注入HTML',async()=>{
  for(const server of ['http://target.example','https://user:pass@target.example','https://target.example/?q=1','https://target.example/#hash','https://target.example/'+ 'x'.repeat(4050)]){
    const x=await registrationSetup();let n=0;x.ctx.fetch=()=>{n++;};x.e.get('#registerServer').value=server;x.e.get('#registerKey').value='secret'.repeat(100);
    await x.ctx.registerMachine(true);assert.equal(n,0,server);assert.equal(x.e.get('#registerKey').value,'');
  }
  const x=await registrationSetup();x.e.get('#registerServer').value='https://target.example/\"<img src=x>';x.ctx.setRegisterServer();
  assert.doesNotMatch(x.ctx.renderRegister(),/<img/);assert.match(x.ctx.renderRegister(),/&lt;img/);
});

test('注册确认B后期间慢status A不能覆盖，较新status B使旧目标A注册失效',async()=>{
  const a=status().server,b='https://new.example';
  const x=await registrationSetup(),reg=deferred(),slow=deferred(),original=x.ctx.mock;
  x.e.get('#registerServer').value=b;x.ctx.fetch=()=>reg.promise;
  const pending=x.ctx.registerMachine(false);x.ctx.mock=op=>op==='status'?slow.promise:original(op);
  const old=x.ctx.loadHeader();reg.resolve(response({backend:'NeedsLogin',server:b,authURL:b+'/auth'}));await pending;
  slow.resolve({ok:true,status:{...status(),backend:'NeedsLogin',server:a}});await old;
  assert.equal(x.run('statusCache.server'),b);assert.equal(x.run('registerAuthURL'),b+'/auth');
  const y=await registrationSetup(),late=deferred(),base=y.ctx.mock;let signal;
  y.ctx.fetch=(url,o)=>{signal=o.signal;return late.promise;};const previous=y.ctx.registerMachine(false);
  y.ctx.mock=op=>op==='status'?Promise.resolve({ok:true,status:{...status(),backend:'NeedsLogin',server:b,authURL:b+'/new'}}):base(op);
  await y.ctx.loadHeader();assert.equal(signal.aborted,true);
  late.resolve(response({backend:'NeedsLogin',server:a,authURL:a+'/old'}));await previous;
  assert.equal(y.run('statusCache.server'),b);assert.equal(y.run('registerAuthURL'),b+'/new');
});

test('失败或无效变更响应使期间慢status失效，不能绕过刷新门闩',async()=>{
  for(const invalid of ['register-failure','logout-unknown','json-error']){
    const x=await registrationSetup(invalid==='logout-unknown'?'Running':'NeedsLogin'),d=deferred(),slow=deferred(),original=x.ctx.mock;
    x.ctx.fetch=()=>d.promise;if(invalid==='logout-unknown')await x.ctx.logoutMachine();
    const pending=invalid==='logout-unknown'?x.ctx.logoutMachine(true):x.ctx.registerMachine(false);
    x.ctx.mock=op=>op==='status'?slow.promise:original(op);const old=x.ctx.loadHeader();
    d.resolve(invalid==='register-failure'?{ok:false,status:409}:invalid==='logout-unknown'?response({backend:'Unknown'}):{ok:true,json:async()=>{throw Error('bad JSON');}});
    await pending;slow.resolve({ok:true,status:{...status(),backend:'NeedsLogin'}});await old;
    assert.equal(x.run('registerNeedsRefresh'),true,invalid);
  }
});

test('较新status确认在途目标B不会取消正常目标注册，旧实际A状态亦不取消',async()=>{
  const x=await registrationSetup(),d=deferred(),original=x.ctx.mock,b='https://new.example';let signal;
  x.e.get('#registerServer').value=b;x.ctx.fetch=(url,o)=>{signal=o.signal;return d.promise;};const pending=x.ctx.registerMachine(false);
  await x.ctx.loadHeader();assert.equal(signal.aborted,false);
  x.ctx.mock=op=>op==='status'?Promise.resolve({ok:true,status:{...status(),backend:'NeedsLogin',server:b}}):original(op);
  await x.ctx.loadHeader();assert.equal(signal.aborted,false);
  d.resolve(response({backend:'NeedsLogin',server:b,authURL:b+'/ok'}));await pending;
  assert.equal(x.run('statusCache.server'),b);assert.equal(x.run('registerAuthURL'),b+'/ok');
});

test('出口与偏好写入共用网络busy，离页不释放，禁止logout及其他网络写入',async()=>{
  for(const op of ['exitset','prefsset']){
    const x=setup();await x.ctx.showTab(op==='exitset'?'exit':'prefs');await tick();const d=deferred(),original=x.ctx.mock;
    x.ctx.mock=(name,arg)=>{if(name===op){x.calls.push(name);return d.promise;}return original(name,arg);};
    let pending;
    if(op==='exitset')pending=x.ctx.doExit();else{const sw=x.e.get('#swDNS');sw.checked=false;pending=sw.events.change();}
    assert.equal(x.run('connBusy'),true,op);
    await x.ctx.showTab('prefs');await tick();
    await x.ctx.doExit();const other=x.e.get('#swLAN');other.checked=true;await other.events.change();
    await x.ctx.showTab('register');let n=0;x.ctx.fetch=()=>{n++;};
    await x.ctx.logoutMachine();await x.ctx.logoutMachine(true);await x.ctx.svcStart();await x.ctx.svcDoStop();await x.ctx.toggleConn();
    assert.equal(n,0);assert.equal(x.run('connBusy'),true);assert.equal(x.e.get('#logoutButton').disabled,true);
    assert.equal(x.calls.filter(name=>['exitset','prefsset','svcstart','svcstop','disconnect'].includes(name)).length,1);
    d.resolve({ok:true});await pending;assert.equal(x.run('connBusy'),false);assert.equal(x.run('curTab'),'register');
    assert.equal(x.e.get('#logoutButton').disabled,false);
  }
});

test('失败超时取消刷新门闩禁止全部网络变更，服务只读不能解锁',async()=>{
  for(const action of ['failure','timeout','cancel']){
    const x=await registrationSetup(),d=deferred(),original=x.ctx.mock;
    x.ctx.fetch=()=>d.promise;const pending=x.ctx.registerMachine(false);
    if(action==='failure')d.resolve({ok:false,status:409});else if(action==='timeout')await x.advance(30000);else await x.hidden(true);
    await tick();assert.equal(x.run('registerNeedsRefresh'),true);
    x.ctx.refreshSvc();await tick();assert.equal(x.e.get('#svcStop').disabled,true);
    x.ctx.mock=op=>op==='svcstatus'?Promise.resolve({ok:true,service:{state:'stopped',installed:true,running:false}}):original(op);
    x.ctx.refreshSvc();await tick();assert.equal(x.e.get('#svcStart').disabled,true);
    x.calls.length=0;await x.ctx.svcStart();await x.ctx.svcDoStop();x.ctx.svcStopArm();x.ctx.svcStopArm();
    assert.ok(!x.calls.some(op=>['svcstart','svcstop'].includes(op)));
    // 不经showTab读status，直接构造已存在的出口与偏好DOM验证写入门闩。
    x.e.get('#content').innerHTML='<input id="swDNS"><input id="swLAN"><select id="exitSel"><option value=""></option></select><button id="exitApply"></button>';
    await x.ctx.bindPrefSwitches(x.run('tabToken'));await x.ctx.doExit();const sw=x.e.get('#swDNS');sw.checked=false;await sw.events.change();
    assert.ok(!x.calls.some(op=>['prefsset','exitset','svcstart','svcstop'].includes(op)));
    assert.equal(x.run('registerNeedsRefresh'),true);
    x.ctx.mock=op=>op==='status'?Promise.resolve({ok:false,error:'offline'}):original(op);await x.ctx.loadHeader();assert.equal(x.run('registerNeedsRefresh'),true);
    x.ctx.mock=original;await x.ctx.loadHeader();assert.equal(x.run('registerNeedsRefresh'),false);
    d.resolve(response({backend:'Running'}));await pending;
  }
});

test('退出ok但未知或缺失backend不清节点不宣成功，必须只读刷新',async()=>{
  for(const backend of [undefined,'Unknown','Running','Stopped']){
    const x=await registrationSetup('Running');x.ctx.fetch=async()=>response({backend,server:''});
    const before=x.calls.filter(op=>op==='status').length;
    await x.ctx.logoutMachine();await x.ctx.logoutMachine(true);
    assert.equal(x.run('statusCache.backend'),'Running');assert.equal(x.run('statusCache.peers.length'),2);
    assert.equal(x.run('registerNeedsRefresh'),true);assert.equal(x.e.get('#logoutButton').disabled,true);
    assert.doesNotMatch(x.e.get('#registerInfo').innerHTML,/已退出登录/);
    assert.equal(x.calls.filter(op=>op==='status').length,before);
  }
});

test('退出失败超时只允许只读刷新，不重发且旧结果不会清新代缓存',async()=>{
  for(const action of ['failure','timeout','leave','hidden']){
    const x=await registrationSetup('Running'),d=deferred(),calls=[];
    x.ctx.fetch=(url,o)=>{calls.push({url,o});return d.promise;};await x.ctx.logoutMachine();const pending=x.ctx.logoutMachine(true);
    if(action==='failure')d.resolve({ok:false,status:409});
    if(action==='timeout')await x.advance(30000);
    if(action==='leave')await x.ctx.showTab('net');if(action==='hidden')await x.hidden(true);
    if(action!=='failure')assert.equal(calls[0].o.signal.aborted,true);
    if(action==='failure'||action==='timeout'){
      await tick();assert.equal(x.e.get('#logoutButton').disabled,true);
      await x.ctx.logoutMachine();await x.ctx.logoutMachine(true);assert.equal(calls.length,1);
      await x.ctx.loadHeader();assert.equal(x.e.get('#logoutButton').disabled,false);
    }
    d.resolve(response({backend:'NeedsLogin'}));await pending;
    assert.equal(x.run('connBusy'),false);assert.equal(x.run('statusCache.backend'),'Running');
    assert.equal(calls.length,1);
  }
});
