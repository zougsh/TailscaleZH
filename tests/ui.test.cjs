const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const vm = require('node:vm');

const root = path.resolve(__dirname, '..');
const html = fs.readFileSync(path.join(root, 'ui.go'), 'utf8')
  .replaceAll('__APP_NAME_EN__','TailscaleZH').replaceAll('__APP_NAME__','Tailscale中文版')
  .replaceAll('__APP_VERSION_JSON__',JSON.stringify('1.0.1')).replaceAll('__APP_VERSION__','1.0.1')
  .replaceAll('__GITHUB_URL__','https://github.com/zougsh/TailscaleZH')
  .replaceAll('__LOGIN_SERVER_JSON__',JSON.stringify('https://headscale.example.com:8443'));
const script = html.match(/<script>([\s\S]*?)<\/script>/)[1];
const source = script.replace(/showTab\('nodes'\);\s*$/, '');
const status = () => ({version:'1', backend:'Running', self:{host:'self', ip:'100.64.0.1'}, peers:[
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
      markup=value;
      if(el===elements.get('#content')) {
        for(const id of ['swDNS','swLAN','pingTarget','pingBtn','pingOut','exitSel','exitApply']) elements.delete('#'+id);
        for(const match of value.matchAll(/<(input|select|button|div)\b([^>]*\bid="([^"]+)"[^>]*)>/g)) {
          const node=element(); node.disabled=/\bdisabled\b/.test(match[2]); elements.set('#'+match[3],node);
          if(match[1]==='select') {
            const rest=value.slice(match.index).match(/^[\s\S]*?<\/select>/)[0];
            const options=[...rest.matchAll(/<option value="([^"]*)"([^>]*)>/g)];
            node.value=(options.find(o=>/\bselected\b/.test(o[2]))||options[0]||['',''])[1];
          }
        }
      }
    }});
    return el;
  }
  for(const id of ['content','hdr','cbDot','cbState','cbMeta','cbBtn','svcState','svcStart','svcStop','toastHost']) elements.set('#'+id,element());
  elements.set('.tabs',element());
  const tabs=['nodes','net','ping','exit','help'].map(tab=>Object.assign(element(),{dataset:{tab}}));
  const ctx=vm.createContext({console, URL, document:{querySelector:s=>elements.get(s)||null,querySelectorAll:()=>tabs,createElement:element},
    window:{},setTimeout:()=>0,clearTimeout(){},requestAnimationFrame(){},fetch(){throw Error('真实网络访问已禁用');}});
  vm.runInContext(source,ctx);
  ctx.notices=[];
  vm.runInContext('toast=(...args)=>notices.push(args)',ctx);
  const calls=[];
  ctx.mock=async op=>{
    calls.push(op);
    if(op==='status') return {ok:true,status:status()};
    if(op==='svcstatus') return {ok:true,service:{state:'running',installed:true,running:true}};
    if(op==='prefs') return {ok:true,pref:{acceptDns:true,allowLanAccess:false}};
    return {ok:true,text:''};
  };
  vm.runInContext('api=(...args)=>mock(...args)',ctx);
  return {ctx,e:elements,calls,tabs,loginNotices:()=>notices,run:s=>vm.runInContext(s,ctx)};
}

test('完整内嵌脚本语法与高清logo引用',()=>{
  new vm.Script(script);
  assert.match(html,/src="\/assets\/logo.png"/);
  assert.doesNotMatch(html,/const ICON=/);
  assert.match(html,/<title>Tailscale中文版 \/ TailscaleZH<\/title>/);
  assert.match(html,/<h1>[^\n]*Tailscale中文版[^\n]*TailscaleZH[^\n]*<\/h1>/);
  assert.match(html,/© 2026 1TaxChina · MIT · 非 Tailscale 官方客户端/);
  assert.doesNotMatch(html,/Tailscale 中文管理|调用系统已装的/);
  const png=fs.readFileSync(path.join(root,'assets','logo256.png'));
  assert.equal(png.readUInt32BE(16),256); assert.equal(png.readUInt32BE(20),256);
});

test('五个tabs和静态/动态按钮、偏好开关都有tips',async()=>{
  const x=setup();
  assert.equal((html.match(/class="tab(?: active)?"[^>]*title=/g)||[]).length,5);
  for(const tag of html.matchAll(/<button\b[^>]*>/g)) assert.match(tag[0],/title=/);
  await x.ctx.showTab('exit');
  for(const id of ['swDNS','swLAN']) assert.match(x.e.get('#content').innerHTML,new RegExp('id="'+id+'"[^>]*title='));
});

test('使用说明独立显示依赖、运行关系和双版本，失败仍可阅读',async()=>{
  const x=setup(); await x.ctx.showTab('help');
  let h=x.e.get('#content').innerHTML;
  for(const text of ['安装依赖','实际运行关系','版本说明','v1.0.1','Tailscale 后台程序','v1','未捆绑官方核心组件','运行不需要官方托盘 App','仍依赖 CLI']) assert.ok(h.includes(text),text);
  assert.match(x.e.get('#hdr').innerHTML,/主程序 v1\.0\.1 · Tailscale v1/);
  assert.ok(!x.calls.some(op=>['connect','disconnect','prefsset','svcstart','svcstop'].includes(op)));
  x.ctx.mock=async()=>({ok:false,error:'unavailable'}); await x.ctx.showTab('help');
  h=x.e.get('#content').innerHTML; assert.match(h,/读取失败或未安装/); assert.match(h,/安装依赖/);
  assert.equal(x.e.get('#hdr').textContent,'主程序 v1.0.1 · Tailscale：读取失败');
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
  await x.ctx.showTab('nodes');assert.match(x.e.get('#content').innerHTML,/共 1 个节点/);
  await x.ctx.showTab('ping');assert.equal(x.e.get('#pingBtn').disabled,true);
  assert.match(x.e.get('#content').innerHTML,/暂无可测试节点/);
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
  await x.ctx.showTab('exit');assert.equal(x.e.get('#swDNS').disabled,true);
  await x.ctx.showTab('ping');d.resolve({ok:true,pref:{acceptDns:true,allowLanAccess:false}});await tick();
  assert.equal(x.e.has('#swDNS'),false);
});

test('prefs失败保持禁用，写入失败回弹，不触发真实API',async()=>{
  const x=setup();await x.ctx.showTab('exit');await tick();
  const sw=x.e.get('#swDNS');assert.equal(sw.checked,true);assert.equal(sw.disabled,false);
  x.ctx.mock=async()=>({ok:false,error:'write failed'});sw.checked=false;await sw.events.change();
  assert.equal(sw.checked,true);assert.equal(sw.disabled,false);
  await x.ctx.showTab('exit');assert.match(x.e.get('#content').innerHTML,/读取失败/);
});

test('出口切换结束不会强跳回出口页',async()=>{
  const x=setup();await x.ctx.showTab('exit');const d=deferred(),original=x.ctx.mock;
  x.ctx.mock=op=>op==='exitset'?d.promise:original(op);
  const pending=x.ctx.doExit();assert.equal(x.e.get('#exitSel').disabled,true);
  await x.ctx.showTab('ping');d.resolve({ok:true});await pending;
  assert.equal(x.run('curTab'),'ping');assert.ok(x.e.has('#pingBtn'));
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
  await x.ctx.showTab('exit');await tick();assert.equal(x.e.get('#swDNS').disabled,true);assert.equal(x.e.get('#swLAN').disabled,true);
  assert.ok(x.ctx.notices.some(args=>args[0].includes('读取偏好失败')));
});

test('不可解析ping保留转义后的原始输出以供排错',async()=>{
  const x=setup();await x.ctx.showTab('ping');x.ctx.mock=async()=>({ok:true,text:'new <format>'});
  await x.ctx.doPing();assert.match(x.e.get('#pingOut').innerHTML,/查看原始测试输出/);assert.match(x.e.get('#pingOut').innerHTML,/new &lt;format&gt;/);
});

test('API仅变更操作POST，参数编码并保留空出口',async()=>{
  const x=setup();vm.runInContext(source.match(/async function api\(op,arg\)\{[\s\S]*?\n\}/)[0],x.ctx);
  const calls=[];x.ctx.fetch=async(url,options)=>{calls.push({url,method:options.method});return {ok:true,json:async()=>({ok:true})};};
  for(const op of ['connect','disconnect','exitset','prefsset','svcstart','svcstop','svcrestart']) await x.ctx.api(op,op==='exitset'?'':'dns=1');
  await x.ctx.api('status');await x.ctx.api('ping','100.64.0.2');
  assert.ok(calls.slice(0,7).every(c=>c.method==='POST'));
  assert.ok(calls.slice(7).every(c=>c.method==='GET'));
  assert.equal(calls[2].url,'/api/exitset');assert.match(calls[3].url,/dns%3D1/);
});

test('登录链接只允许控制服务https和指定端口，桥调用不替换面板',async()=>{
  for(const url of ['https://headscale.example.com:8443/register/abc','https://headscale.example.com:443/register/abc','https://evil.example/register/abc','https://u:p@headscale.example.com:8443/register/abc']) {
    const x=setup();await x.ctx.loadHeader();x.run('statusCache.backend="NeedsLogin"');const original=x.ctx.mock;
    x.ctx.mock=op=>op==='connect'?Promise.resolve({ok:true,text:'Log in: '+url}):original(op);
    await x.ctx.toggleConn();const valid=url==='https://headscale.example.com:8443/register/abc';
    assert.equal(x.loginNotices().length,valid?1:0);
    if(valid){const div=x.loginNotices()[0];assert.match(div.innerHTML,/noopener noreferrer/);
      let opened,prevented=false;x.ctx.window.openExternal=u=>{opened=u;return Promise.resolve();};
      div.querySelector('a').onclick({preventDefault(){prevented=true;}});assert.equal(opened,url);assert.equal(prevented,true);
    }
  }
});
