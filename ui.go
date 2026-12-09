package main

// ---- 嵌入式图形界面（WebView2 渲染，蓝色系浅色主题，配品牌盾牌图标）----
const indexHTML = `<!DOCTYPE html>
<html lang="zh-CN">
<head>
<meta charset="utf-8">
<title>tailscale中文版</title>
<style>
  *{box-sizing:border-box;margin:0;padding:0}
  body{font-family:"Segoe UI","Microsoft YaHei",sans-serif;background:#eef2ff;color:#1e293b;
       padding:20px;font-size:14px;height:100vh;display:flex;flex-direction:column}
  h1{font-size:20px;color:#0f172a;display:flex;align-items:center;gap:9px}
  .brand{display:inline-block;width:30px;height:30px;border-radius:7px;overflow:hidden;flex:none;vertical-align:-3px}
  .brand img{width:30px;height:30px;display:block;border:0}
  .sub{color:#64748b;font-size:12px;margin:5px 0 12px}

  /* 顶部合并状态条：连接状态 + 后台服务 + 操作按钮（单行） */
  .topbar{background:#fff;border:1px solid #e2e8f0;border-radius:12px;padding:12px 16px;
          display:flex;align-items:center;gap:14px;margin-bottom:14px;flex-wrap:wrap;
          box-shadow:0 1px 3px rgba(30,41,59,.06)}
  .topbar .bigdot{width:14px;height:14px;border-radius:50%;flex:none}
  .topbar .bigdot.on{background:#22c55e;box-shadow:0 0 0 4px #22c55e22}
  .topbar .bigdot.off{background:#94a3b8;box-shadow:0 0 0 4px #94a3b822}
  .topbar .ctxt{min-width:0}
  .topbar .cstate{font-size:15px;font-weight:600;color:#0f172a;line-height:1.3}
  .topbar .cmeta{font-size:12px;color:#64748b;margin-top:2px;word-break:break-all}
  .topbar .divider{width:1px;align-self:stretch;background:#e2e8f0;flex:none}
  .topbar .svcwrap{display:flex;align-items:center;gap:8px;flex:none}
  .svclabel{color:#64748b;font-weight:600;font-size:13px}
  .svcstate{font-weight:600;font-size:13px}
  .svcstate.running{color:#16a34a}
  .svcstate.stopped{color:#dc2626}
  .svcstate.notinstalled,.svcstate.unknown{color:#d97706}
  .topbar .btn{margin-right:0;padding:6px 12px;font-size:12px}
  .topbar .bigbtn{margin-left:auto}
  .bigbtn{border:none;border-radius:9px;padding:10px 20px;font-size:14px;font-weight:600;
          cursor:pointer;color:#fff;transition:.15s;flex:none}
  .bigbtn:hover{filter:brightness(.94)}
  .bigbtn.disconnect{background:linear-gradient(135deg,#f87171,#ef4444)}
  .bigbtn.connect{background:linear-gradient(135deg,#3b82f6,#4f46e5)}
  .bigbtn:disabled{opacity:.6;cursor:not-allowed}

  .tabs{display:flex;gap:6px;margin-bottom:14px}
  .tab{background:#fff;border:1px solid #e2e8f0;color:#475569;border-radius:9px;
       padding:8px 15px;cursor:pointer;font-size:13px;user-select:none;transition:.15s}
  .tab:hover{border-color:#93c5fd;color:#2563eb}
  .tab.active{background:linear-gradient(135deg,#3b82f6,#4f46e5);color:#fff;border-color:transparent;font-weight:600}

  /* 子 Tab */
  .subtabs{display:flex;gap:4px;margin-bottom:12px;border-bottom:1px solid #e2e8f0}
  .subtab{background:none;border:none;color:#64748b;padding:8px 12px;cursor:pointer;
          font-size:13px;user-select:none;transition:.15s;border-bottom:2px solid transparent}
  .subtab:hover{color:#2563eb}
  .subtab.active{color:#2563eb;border-bottom:2px solid #3b82f6;font-weight:600}
  .card{background:#fff;border:1px solid #e2e8f0;border-radius:12px;padding:18px;
        flex:1;overflow:auto;box-shadow:0 1px 3px rgba(30,41,59,.06)}
  .foot{color:#64748b;font-size:11px;text-align:center;margin-top:10px;line-height:1.6}
  .foot a{color:#64748b}
  .row{display:flex;align-items:center;gap:10px;flex-wrap:wrap;margin-bottom:14px}
  .dot{width:9px;height:9px;border-radius:50%;display:inline-block}
  .on{background:#22c55e}.off{background:#cbd5e1}

  /* 徽章 */
  .badge{display:inline-flex;align-items:center;gap:5px;border-radius:999px;padding:3px 10px;
         font-size:12px;font-weight:500;white-space:nowrap}
  .badge.direct{background:#dcfce7;color:#15803d}
  .badge.ondemand{background:#dbeafe;color:#1d4ed8}
  .badge.relay{background:#e0e7ff;color:#4338ca}
  .badge.unknown{background:#f1f5f9;color:#64748b}
  .badge.exit{background:#fef3c7;color:#b45309}

  table{width:100%;border-collapse:collapse}
  th,td{text-align:left;padding:9px 10px;border-bottom:1px solid #f1f5f9}
  th{color:#64748b;font-weight:600;font-size:12px}
  tr.self{background:#eff6ff}
  tr:last-child td{border-bottom:none}
  .host{font-weight:600;color:#0f172a}
  .mutecell{color:#64748b}

  .btn{background:linear-gradient(135deg,#3b82f6,#4f46e5);color:#fff;border:none;border-radius:8px;
       padding:8px 15px;cursor:pointer;font-size:13px;margin-right:8px;font-weight:500;transition:.15s}
  .btn:hover{filter:brightness(.94)}
  .btn:disabled{opacity:.6;cursor:not-allowed}
  .btn.ghost{background:#fff;color:#475569;border:1px solid #e2e8f0}
  .btn.ghost:hover{border-color:#93c5fd;color:#2563eb;filter:none}
  select{background:#fff;color:#1e293b;border:1px solid #cbd5e1;border-radius:8px;
         padding:7px 10px;font-size:13px;margin-right:8px}
  select:disabled{opacity:.6;cursor:not-allowed}
  input[type="url"],input[type="password"],input[type="text"]{
    background:#fff;color:#1e293b;border:1px solid #cbd5e1;border-radius:8px;
    padding:8px 12px;font-size:13px;font-family:inherit;
    transition:border-color .15s,box-shadow .15s}
  input[type="url"]:focus,input[type="password"]:focus,input[type="text"]:focus{
    outline:none;border-color:#3b82f6;box-shadow:0 0 0 3px rgba(59,130,246,.1)}
  input[type="url"]:disabled,input[type="password"]:disabled{
    opacity:.6;cursor:not-allowed;background:#f8fafc}

  /* 友好结果卡 */
  .friendly{background:#f8fafc;border:1px solid #eef2f7;border-radius:10px;padding:12px;margin-bottom:10px}
  .fr-title{font-size:14px;color:#0f172a;margin-bottom:8px;font-weight:700}
  .metrics{display:flex;flex-wrap:wrap;gap:10px}
  .metric{background:#fff;border:1px solid #e8eef6;border-radius:9px;padding:10px 14px;min-width:120px}
  .metric .k{font-size:11px;color:#64748b;margin-bottom:4px}
  .metric .v{font-size:14px;font-weight:600;color:#0f172a}
  .metric .v.good{color:#16a34a}.metric .v.warn{color:#d97706}.metric .v.bad{color:#dc2626}
  .pingok{display:flex;align-items:center;gap:10px;font-size:15px;color:#0f172a}
  .pingok .ms{font-weight:700;color:#2563eb}

  /* 折叠原始信息 */
  details.raw{margin-top:10px;border:1px solid #eef2f7;border-radius:8px;background:#fbfcfe}
  details.raw>summary{cursor:pointer;padding:9px 12px;font-size:12px;color:#64748b;user-select:none}
  details.raw>summary:hover{color:#2563eb}
  details.raw[open]>summary{border-bottom:1px solid #eef2f7}
  details.raw .rawbody{padding:10px 12px}

  pre{background:#0f172a;color:#e2e8f0;border-radius:8px;padding:12px;
      white-space:pre-wrap;word-break:break-all;font-family:Consolas,monospace;
      font-size:12px;overflow:auto;max-height:320px}
  .muted{color:#64748b;font-size:12px;margin-top:10px}
  .loading{color:#64748b;display:inline-flex;align-items:center;gap:8px}
  .loading:before{content:"⟳";display:inline-block;animation:spin 1s linear infinite;font-size:16px}
  @keyframes spin{from{transform:rotate(0deg)}to{transform:rotate(360deg)}}
  .errbox{background:#fef2f2;border:1px solid #fecaca;color:#b91c1c;border-radius:9px;padding:12px}
  .warnbox{background:#fffbeb;border:1px solid #fde68a;color:#92400e;border-radius:9px;padding:10px 12px;font-size:13px;line-height:1.6}
  .prow{padding:10px 0;border-bottom:1px solid #f1f5f9}
  .prow:last-child{border-bottom:none}
  .phead{display:flex;align-items:center;gap:10px;flex-wrap:wrap}
  .ptitle{font-weight:600;font-size:14px}
  .scope{display:inline-block;margin-left:8px;padding:2px 8px;border-radius:999px;font-size:11px;font-weight:500;background:#eef2ff;color:#4338ca;vertical-align:1px}
  .pdesc{color:#64748b;font-size:12.5px;margin-top:6px;line-height:1.6;max-width:520px}
  .switch{position:relative;width:40px;height:22px;flex:none}
  .switch input{position:absolute;inset:0;opacity:0;margin:0;cursor:pointer}
  .switch i{position:absolute;inset:0;background:#cbd5e1;border-radius:999px;transition:.2s}
  .switch i:before{content:"";position:absolute;width:18px;height:18px;border-radius:50%;background:#fff;top:2px;left:2px;transition:.2s}
  .switch input:checked + i{background:#3b82f6}
  .switch input:checked + i:before{left:20px}
  .switch input:disabled + i{background:#e2e8f0;opacity:.6}

  /* toast */
  #toastHost{position:fixed;top:14px;right:14px;z-index:9999;display:flex;flex-direction:column;gap:8px;pointer-events:none}
  .toast{pointer-events:auto;min-width:220px;max-width:360px;background:#0f172a;color:#fff;border-radius:8px;
         padding:9px 14px;font-size:13px;line-height:1.5;box-shadow:0 4px 14px rgba(15,23,42,.25);
         opacity:0;transform:translateY(-6px);transition:.2s}
  .toast.show{opacity:1;transform:none}
  .toast.ok{background:#14532d}
  .toast.err{background:#7f1d1d}
  .toast.warn{background:#92400e}
  .toast .undo{color:#93c5fd;cursor:pointer;text-decoration:underline}
</style>
</head>
<body>
  <h1><span class="brand"><img id="brandIcon" src="/assets/logo.png" alt="TailscaleZH"></span><span style="color:#94a3b8;font-weight:400" aria-hidden="true">|</span>Tailscale Ver __APP_VERSION__</h1>
  <div class="sub" id="hdr">依赖 tailscale：Ver 读取中…</div>

  <div class="topbar">
    <span class="bigdot off" id="cbDot"></span>
    <div class="ctxt">
      <div class="cstate" id="cbState">读取中…</div>
      <div class="cmeta" id="cbMeta">正在获取状态…</div>
    </div>
    <div class="divider"></div>
    <div class="svcwrap">
      <span class="svclabel" title="Tailscale 后台服务：关着它，连接/设置都无法生效">后台服务</span>
      <span id="svcState" class="svcstate">检测中…</span>
      <button class="btn ghost" id="svcStart" title="启动 Tailscale 后台服务（需管理员权限）" onclick="svcStart()" disabled>启动</button>
      <button class="btn ghost" id="svcStop" title="停止后台服务，VPN 会断开；3 秒内再次点击确认" onclick="svcStopArm()" disabled>停止</button>
    </div>
    <button class="bigbtn connect" id="cbBtn" title="连接或断开 Tailscale 网络" onclick="toggleConn()" disabled>连接</button>
  </div>

  <div class="tabs">
    <div class="tab active" data-tab="nodes" title="查看网络里所有设备，测试连通和延迟">全网节点</div>
    <div class="tab" data-tab="net" title="检测本机网络环境，管理出口节点">网络配置</div>
    <div class="tab" data-tab="prefs" title="DNS、本地网络访问、开机自启动等参数配置">参数配置</div>
    <div class="tab" data-tab="register" title="注册本机到 Tailscale 官方或自建 Headscale 服务器">注册配置</div>
    <div class="tab" data-tab="help" title="查看安装依赖、运行关系与各组件版本">使用说明</div>
  </div>
  <div class="card" id="content"><span class="loading">加载中…</span></div>

  <div class="foot">© 2026 1TaxChina · MIT · 非 Tailscale 官方客户端 · <a href="__GITHUB_URL__" target="_blank" rel="noopener noreferrer" title="打开 TailscaleZH 的 GitHub 项目主页" onclick="return openProjectLink(event,this.href)">GitHub</a></div>

  <div id="toastHost"></div>

<script>
const appVersion=__APP_VERSION_JSON__;
const loginServer=__LOGIN_SERVER_JSON__;
const $=s=>document.querySelector(s);
let curTab='nodes';
let curSubTab={nodes:'status',net:'status',register:'browser'};  // 各页面的子 Tab 状态
let statusCache=null;
let headerToken=0, svcToken=0, connBusy=false, svcBusy=false;

// 发起请求：面板由本地 HTTP 服务托管，直接 fetch /api/<op>?arg=...
async function api(op,arg){
  try{
    const q=arg?('?arg='+encodeURIComponent(arg)):'';
    const mutation=['connect','disconnect','exitset','prefsset','autostartset','svcstart','svcstop','svcrestart'].includes(op);
    const r=await fetch('/api/'+op+q,{method:mutation?'POST':'GET'});
    if(!r.ok) return {ok:false,error:'HTTP '+r.status};
    return await r.json();
  }catch(e){ return {ok:false,error:'请求异常: '+e}; }
}

function stateDot(on){return '<span class="dot '+(on?'on':'off')+'"></span>';}
function esc(s){return String(s==null?"":s).replace(/[&<>"']/g,c=>({"&":"&amp;","<":"&lt;",">":"&gt;","\"":"&quot;","'":"&#39;"}[c]));}

// ---- 轻量 toast（非阻塞、不抢焦点，替代原生 alert/confirm）----
function toast(msg,type,undoFn){
  const host=$("#toastHost");
  const el=document.createElement("div");
  el.className="toast "+(type||"info");
  el.textContent=msg;
  if(undoFn){
    const u=document.createElement("span");
    u.className="undo"; u.textContent=" 撤销"; u.style.pointerEvents="auto";
    u.onclick=()=>{undoFn();el.remove();};
    el.appendChild(u);
  }
  host.appendChild(el);
  requestAnimationFrame(()=>el.classList.add("show"));
  setTimeout(()=>{el.classList.remove("show");setTimeout(()=>el.remove(),250);},3800);
}
// CLI 错误 → 大白话（未命中则原样 + 前缀，方便排错）
function friendlyErr(e){
  const s=String(e||"");
  const map=[
    [/not logged in|no such user|login server|auth|未登录/i,"尚未登录 Tailscale。若看到登录链接请在浏览器打开完成登录。"],
    [/timeout|超时|timed out/i,"命令超时。请确认「后台服务」在运行中。"],
    [/access denied|拒绝|权限|elevation|UAC/i,"需要管理员权限。若弹出 UAC 请点「是」。"],
    [/service.*not found|未安装|no tailscale|not installed/i,"未检测到 Tailscale 服务，请先安装官方 Tailscale。"],
    [/no such host|lookup|无法解析|name resolution/i,"域名解析失败。请检查系统 DNS，或在「出口节点」页核对「DNS 走 Tailscale」。"]
  ];
  for(const [re,t] of map) if(re.test(s)) return t;
  return "操作失败："+s;
}

// 最小化到系统托盘：隐藏面板窗口（进程常驻）。
function hideToTray(){ if(window.hidePanel) window.hidePanel(); }

// 连接方式徽章：直连=绿，可直连=蓝，经中继=靛蓝，未知=灰
function connBadge(conn){
  if(!conn) return '<span class="badge unknown">未知</span>';
  if(conn==='直连') return '<span class="badge direct">⚡ 直连</span>';
  if(conn==='可直连') return '<span class="badge unknown">待检测</span>';
  if(conn.indexOf('经中继')===0){
    const m=conn.match(/经中继\(([^)]+)\)/);
    const r=m?m[1]:''; 
    return '<span class="badge relay">🔀 经中继'+(r?' · '+esc(r):'')+'</span>';
  }
  return '<span class="badge unknown">'+esc(conn)+'</span>';
}

function backendText(b){
  if(b==="Running") return "已连接";
  if(b==="NeedsLogin") return "未登录";
  if(b==="Stopped") return "已停止";
  if(b==="NeedsMachineAuth") return "等待审批";
  return b||"未知";
}

function openProjectLink(event,url){
  if(!window.openExternal) return true;
  event.preventDefault();
  Promise.resolve(window.openExternal(url)).catch(err=>toast("打开 GitHub 失败："+err,"err"));
  return false;
}

function renderHelp(s){
  const backend=s&&s.version?('v'+esc(s.version)):'读取失败或未安装';
  return '<div class="friendly"><div class="fr-title">版本信息</div>'+
    '<div class="row" style="margin-bottom:0"><div class="metric" style="flex:1;margin:0"><div class="k">TailscaleZH</div><div class="v">v'+esc(appVersion)+'</div></div>'+
    '<div class="metric" style="flex:1;margin:0"><div class="k">Tailscale 后台</div><div class="v">'+backend+'</div></div></div></div>'+
    '<div class="friendly"><div class="fr-title">安装依赖</div>'+
    '<p style="line-height:1.6;margin:0 0 8px"><b>系统要求：</b>Windows 10/11（64 位）</p>'+
    '<p style="line-height:1.6;margin:0 0 8px"><b>必需组件：</b>WebView2 Runtime · Tailscale CLI + 后台服务 · 虚拟网卡驱动</p>'+
    '<div class="warnbox" style="margin-bottom:8px">本程序未捆绑官方核心组件，首次使用需安装。</div>'+
    '<p class="muted" style="margin:0"><a href="'+officialDownloadURL+'" rel="noopener noreferrer" onclick="return openRegistrationLink(event,this.href)">官方 Windows 下载</a></p></div>'+
    '<div class="friendly"><div class="fr-title">运行关系</div>'+
    '<p style="line-height:1.6;font-family:Consolas,monospace;background:#f8fafc;padding:8px;border-radius:6px;margin:0 0 8px">本程序 → 官方 CLI → 后台服务 → 虚拟网卡</p>'+
    '<p style="line-height:1.6;margin:0 0 6px">运行不依赖官方托盘 App，但需要 CLI、后台服务、驱动和 WebView2。</p>'+
    '<div class="muted" style="margin:0">关闭窗口会收起到托盘，断开连接只停止 VPN，不停止后台服务。</div></div>'+
    '<div class="friendly"><div class="fr-title">使用顺序</div>'+
    '<ol style="line-height:1.8;margin:0 0 0 20px">'+
    '<li>安装依赖（WebView2 + Tailscale）</li>'+
    '<li>打开本程序</li>'+
    '<li>连接网络并完成登录</li>'+
    '<li>查看节点 / 测试连接</li></ol></div>';
}

const officialAccountURL='https://login.tailscale.com/start';
const officialDownloadURL='https://tailscale.com/download/windows';
let registerGeneration=0, registerTask=null, registerPoll=0, registerDeadline=0;
let registerAuthURL='', registerMessage='', registerServer=loginServer, registerNeedsRefresh=false;
let logoutExpectedServer='';

function verifiedServer(raw){
  if(typeof raw!=='string'||!/^https:\/\/[^\s\\]+$/.test(raw)) return '';
  try{
    const u=new URL(raw);
    if(u.protocol==='https:'&&u.hostname&&!u.username&&!u.password&&!raw.includes('?')&&!raw.includes('#')) return raw;
  }catch(e){}
  return '';
}
function allowedAuthURL(raw){
  if(typeof raw!=='string'||!/^https:\/\/[^\s\\]+$/.test(raw)) return '';
  try{
    const actual=verifiedServer(statusCache&&statusCache.server);
    if(!actual) return '';
    const u=new URL(raw), server=new URL(actual);
    const authority=raw.slice(8).split(/[/?#]/)[0];
    if(u.protocol==='https:'&&!u.username&&!u.password&&authority===u.host&&
       (u.host===server.host||u.host==='login.tailscale.com')) return raw;
  }catch(e){}
  return '';
}
function openRegistrationLink(event,url){
  event.preventDefault();
  if(url!==officialAccountURL&&url!==officialDownloadURL&&!allowedAuthURL(url)) return false;
  if(!window.openExternal){ toast('无法打开系统浏览器，请确认宿主桥可用。','err'); return false; }
  try{ Promise.resolve(window.openExternal(url)).catch(()=>toast('打开系统浏览器失败。','err')); }
  catch(e){ toast('打开系统浏览器失败。','err'); }
  return false;
}
function renderRegister(){
  const backend=statusCache&&statusCache.backend;
  const backendText=backend==='Running'?'已连接':(backend==='Stopped'?'已停止':(backend==='NeedsLogin'?'未登录':(backend==='NeedsMachineAuth'?'等待审批':'未知')));
  const actual=verifiedServer(statusCache&&statusCache.server);
  const serverType=actual?(actual.includes('tailscale.com')?'Tailscale 官方':'自建 Headscale'):'未知';

  let h='<div class="friendly"><div class="fr-title">当前状态</div>'+
    '<div class="row" style="margin-bottom:8px"><div style="flex:1"><p style="margin:0 0 4px">状态：<b>'+backendText+'</b></p>'+
    '<p style="margin:0 0 4px">服务器：<span id="actualServer" style="font-weight:600;color:#0f172a"></span></p>'+
    '<p style="margin:0">服务器类型：<b>'+serverType+'</b></p></div></div>'+
    '<div id="registerInfo" class="warnbox" role="status" style="margin:0 0 8px"></div>'+
    '<div class="row" style="margin-bottom:0"><button id="registerRefresh" class="btn ghost" title="只读刷新当前状态，不重发注册或退出请求" onclick="refreshRegistration()">刷新状态</button>'+
    '<button id="logoutButton" class="btn ghost" style="border-color:#fecaca;color:#b91c1c" title="退出当前服务器登录，确认风险后执行；不会自动注册" onclick="logoutMachine()" disabled>退出登录</button></div>'+
    '<div id="logoutRisk" style="margin-top:10px"></div>'+
    '<p class="muted" style="margin:8px 0 0"><a href="'+officialAccountURL+'" rel="noopener noreferrer" onclick="return openRegistrationLink(event,this.href)">官方账号注册</a></p></div>';

  h+='<div class="subtabs">';
  h+='<button class="subtab'+(curSubTab.register==='browser'?' active':'')+'" title="打开系统浏览器完成账号登录授权" onclick="switchSubTab(\'register\',\'browser\')">浏览器注册</button>';
  h+='<button class="subtab'+(curSubTab.register==='authkey'?' active':'')+'" title="使用服务器端预生成的接入码注册" onclick="switchSubTab(\'register\',\'authkey\')">接入码注册</button>';
  h+='</div>';

  if(curSubTab.register==='browser'){
    h+=renderBrowserRegister();
  }else{
    h+=renderAuthKeyRegister();
  }

  return h;
}

function renderBrowserRegister(){
  return '<div class="friendly"><div class="fr-title">简介</div>'+
    '<p style="margin:0">打开浏览器登录账号并授权，适合首次使用或桌面环境。</p></div>'+
    '<details class="raw" style="margin-bottom:10px"><summary>查看详细步骤</summary><div class="rawbody">'+
    '<ol style="line-height:1.8;margin:0 0 10px 20px">'+
    '<li>输入服务器地址</li>'+
    '<li>点击「浏览器注册」</li>'+
    '<li>自动打开系统浏览器</li>'+
    '<li>在浏览器中登录账号</li>'+
    '<li>点击「授权」或「连接」</li>'+
    '<li>返回本页等待注册完成（程序自动轮询状态）</li></ol>'+
    '<b>服务器类型差异：</b>'+
    '<table style="margin-top:8px"><thead><tr><th></th><th>Tailscale 官方</th><th>自建 Headscale</th></tr></thead><tbody>'+
    '<tr><td><b>服务器地址</b></td><td>固定：https://controlplane.tailscale.com</td><td>自定义：如 https://headscale.example.com</td></tr>'+
    '<tr><td><b>账号来源</b></td><td>Tailscale 官方账号</td><td>自建用户系统</td></tr>'+
    '<tr><td><b>浏览器页面</b></td><td>login.tailscale.com</td><td>自建服务器登录页</td></tr>'+
    '</tbody></table></div></details>'+
    '<div class="row"><label for="registerServer" style="min-width:60px;font-weight:600">服务器</label>'+
    '<input id="registerServer" type="url" maxlength="2048" autocomplete="off" spellcheck="false" aria-label="注册目标服务器" value="'+esc(registerServer)+'" oninput="setRegisterServer()" style="flex:1;min-width:200px"></div>'+
    '<div class="row" style="margin-bottom:0"><button id="registerBrowser" class="btn" title="向目标服务器请求浏览器注册链接，打开系统浏览器完成登录" onclick="registerMachine(false)" disabled>浏览器注册</button></div>';
}

function renderAuthKeyRegister(){
  return '<div class="friendly"><div class="fr-title">简介</div>'+
    '<p style="margin:0">输入服务器端预先生成的接入码，无需浏览器，适合自动化部署。</p></div>'+
    '<details class="raw" style="margin-bottom:10px"><summary>查看详细步骤</summary><div class="rawbody">'+
    '<ol style="line-height:1.8;margin:0 0 10px 20px">'+
    '<li>在服务器端生成接入码</li>'+
    '<li>输入服务器地址和接入码</li>'+
    '<li>点击「使用接入码注册」</li>'+
    '<li>程序直接使用接入码向服务器注册</li></ol>'+
    '<b>接入码生成方式：</b>'+
    '<table style="margin-top:8px"><thead><tr><th></th><th>Tailscale 官方</th><th>自建 Headscale</th></tr></thead><tbody>'+
    '<tr><td><b>生成方式</b></td><td>管理后台 Web 界面</td><td>命令行生成</td></tr>'+
    '<tr><td><b>生成地址/命令</b></td><td>https://login.tailscale.com/admin/settings/keys</td><td>headscale preauthkeys create --user &lt;用户名&gt;</td></tr>'+
    '<tr><td><b>接入码格式</b></td><td>tskey-auth-…</td><td>headscale-…</td></tr>'+
    '</tbody></table></div></details>'+
    '<div class="row" style="margin-bottom:8px"><label for="registerServer" style="min-width:60px;font-weight:600">服务器</label>'+
    '<input id="registerServer" type="url" maxlength="2048" autocomplete="off" spellcheck="false" aria-label="注册目标服务器" value="'+esc(registerServer)+'" oninput="setRegisterServer()" style="flex:1;min-width:200px"></div>'+
    '<div class="row" style="margin-bottom:0"><label for="registerKey" style="min-width:60px;font-weight:600">接入码</label>'+
    '<input id="registerKey" type="password" maxlength="2048" autocomplete="off" spellcheck="false" aria-label="接入码" placeholder="仅本次提交，不保存" style="flex:1;min-width:200px">'+
    '<button id="registerSubmit" class="btn" title="使用接入码注册本机，提交后立即清空" onclick="registerMachine(true)" disabled>使用接入码注册</button></div>';
}

function renderPrefs(){
  return '<div class="friendly"><div class="fr-title">网络设置</div>'+
    '<div class="prow"><div class="phead"><span class="ptitle">DNS 走 Tailscale <span class="scope">全局</span></span>'+
    '<label class="switch"><input type="checkbox" id="swDNS" title="接受 Tailscale 管理后台配置的 DNS" aria-label="DNS 走 Tailscale" disabled><i></i></label></div>'+
    '<div class="pdesc">接受管理后台配置的 DNS（含 MagicDNS 或分流 DNS）。</div></div>'+
    '<div class="prow" style="border-bottom:none"><div class="phead"><span class="ptitle">允许访问本地网络 <span class="scope">仅走出口时</span></span>'+
    '<label class="switch"><input type="checkbox" id="swLAN" title="使用出口节点时允许直连本地局域网" aria-label="允许访问本地网络" disabled><i></i></label></div>'+
    '<div class="pdesc">开启后走出口仍可直连局域网设备（NAS/打印机等）。</div></div></div>'+
    '<div class="friendly"><div class="fr-title">应用设置</div>'+
    '<div class="prow" style="border-bottom:none"><div class="phead"><span class="ptitle">开机自启动 <span class="scope">当前用户</span></span>'+
    '<label class="switch"><input type="checkbox" id="swAutostart" title="当前用户登录后启动到托盘，不改变网络连接" aria-label="开机自启动" disabled><i></i></label></div>'+
    '<div class="pdesc">当前用户登录后启动到托盘，不改变网络连接。若被系统禁用，请到任务管理器的「启动应用」检查。</div></div></div>';
}
function setRegisterServer(){
  if($('#registerServer')) registerServer=$('#registerServer').value;
}
function cancelLogout(){
  logoutExpectedServer='';
  if($('#logoutRisk')) $('#logoutRisk').innerHTML='';
}
async function refreshRegistration(){
  if(connBusy||svcBusy||curTab!=='register'||document.hidden) return;
  stopRegisterWait();
  await loadHeader(()=>curTab==='register'&&!document.hidden);
}
function updateRegister(){
  if(curTab!=='register'||!$('#registerInfo')) return;
  const backend=statusCache&&statusCache.backend;
  const actual=verifiedServer(statusCache&&statusCache.server);
  if($('#actualServer')) $('#actualServer').textContent=actual||'未知（未核实）';
  if(logoutExpectedServer&&logoutExpectedServer!==actual) cancelLogout();
  let message=registerMessage||'可选择浏览器注册或使用接入码。';
  if(!registerNeedsRefresh){
    if(backend==='Running'||backend==='Stopped') message='本机已注册，无需重新注册。';
    if(backend==='NeedsMachineAuth') message='本机正在等待设备审批，请联系当前服务器的管理员。';
    if(!backend) message='状态读取失败，请刷新状态。';
  }
  const url=backend==='NeedsLogin'&&!registerNeedsRefresh?allowedAuthURL(registerAuthURL):'';
  $('#registerInfo').innerHTML='当前状态：'+esc(backendText(backend))+'。'+esc(message)+
    (url?' <a href="'+esc(url)+'" rel="noopener noreferrer" onclick="return openRegistrationLink(event,this.href)">打开登录页</a>':'');
  const busy=connBusy||svcBusy||document.hidden;
  const disabled=busy||registerNeedsRefresh||backend!=='NeedsLogin';
  if($('#registerBrowser')) $('#registerBrowser').disabled=disabled;
  if($('#registerSubmit')) $('#registerSubmit').disabled=disabled;
  if($('#registerKey')) $('#registerKey').disabled=disabled;
  if($('#registerServer')) $('#registerServer').disabled=busy;
  if($('#registerRefresh')) $('#registerRefresh').disabled=busy;
  const logoutDisabled=busy||registerNeedsRefresh||!actual||!['Running','Stopped','NeedsLogin','NeedsMachineAuth'].includes(backend);
  if($('#logoutButton')) $('#logoutButton').disabled=logoutDisabled;
  if($('#logoutConfirm')) $('#logoutConfirm').disabled=$('#logoutButton').disabled;
}
function stopRegisterWait(){
  ++registerGeneration; ++headerToken;
  cancelLogout();
  clearTimeout(registerPoll); registerPoll=0; registerDeadline=0;
  if(registerTask) registerTask.cancel();
}
function startRegisterPoll(){
  const my=registerGeneration;
  registerDeadline=Date.now()+120000;
  const valid=()=>my===registerGeneration&&curTab==='register'&&!document.hidden&&Date.now()<registerDeadline;
  const poll=async()=>{
    registerPoll=0;
    if(!valid()) return;
    const s=await loadHeader(valid);
    if(!valid()||!s||!['NeedsLogin','NeedsMachineAuth'].includes(s.backend)) return;
    registerPoll=setTimeout(poll,Math.min(2000,registerDeadline-Date.now()));
  };
  registerPoll=setTimeout(poll,2000);
}
async function logoutMachine(confirmed=false){
  if(connBusy||svcBusy||registerNeedsRefresh||curTab!=='register'||document.hidden) return;
  const actual=verifiedServer(statusCache&&statusCache.server);
  if(!actual||!['Running','Stopped','NeedsLogin','NeedsMachineAuth'].includes(statusCache&&statusCache.backend)) return;
  if(!confirmed){
    logoutExpectedServer=actual;
    $('#logoutRisk').innerHTML='<div class="warnbox">退出 '+esc(actual)+' 将立即断网，并使本机登录失效；ephemeral（临时）节点可能被删除，无法直接恢复。退出后不会自动注册。'+
      '<div class="row" style="margin-top:10px"><button id="logoutConfirm" class="btn" title="确认上述断网、登录失效和临时节点风险" onclick="logoutMachine(true)">确认退出登录</button>'+
      '<button id="logoutCancel" class="btn ghost" title="取消退出，保持当前登录" onclick="cancelLogout()">取消</button></div></div>';
    return;
  }
  if(logoutExpectedServer!==actual){ cancelLogout(); return; }
  await registerMachine(false,actual);
}
async function registerMachine(byKey,logoutServer=''){
  if(connBusy||svcBusy||registerNeedsRefresh||curTab!=='register'||document.hidden) return;
  const logout=!!logoutServer;
  if(logout&&(logoutExpectedServer!==logoutServer||verifiedServer(statusCache&&statusCache.server)!==logoutServer)) return;
  if(!statusCache||(!logout&&statusCache.backend!=='NeedsLogin')){ updateRegister(); return; }
  setRegisterServer();
  const server=registerServer;
  const keyEl=$('#registerKey');
  let key=!logout&&byKey&&keyEl?keyEl.value:'';
  if(keyEl) keyEl.value='';
  if(!logout&&((byKey&&!key)||key.length>2048||!verifiedServer(server)||new TextEncoder().encode(JSON.stringify({key,server})).length>4096)){
    registerMessage='请输入有效 HTTPS 目标服务器和接入码；接入码最多 2048 个字符，且请求不能超过 4 KiB。'; updateRegister(); return;
  }
  const body=logout?JSON.stringify({confirm:true,expectedServer:logoutServer}):JSON.stringify({key,server});
  stopRegisterWait();
  const my=registerGeneration, controller=new AbortController();
  connBusy=true; $('#cbBtn').disabled=true; $('#svcStart').disabled=true; $('#svcStop').disabled=true;
  registerNeedsRefresh=true; registerAuthURL='';
  registerMessage=logout?'正在退出登录…':'正在请求注册…'; updateRegister();
  let cancel, timer;
  const cancelled=new Promise(resolve=>{cancel=()=>resolve(null);});
  const task={op:logout?'logout':'register',server,actualServer:verifiedServer(statusCache.server),expectedServer:logoutServer,cancel(){
    controller.abort(); cancel(); clearTimeout(timer);
    if(registerTask===task){
      registerTask=null; connBusy=false;
      if(registerMessage==='正在请求注册…'||registerMessage==='正在退出登录…') registerMessage='请求已取消，请只读刷新状态后再操作。';
      $('#cbBtn').disabled=svcBusy; refreshSvc(); updateRegister();
    }
  }};
  registerTask=task;
  timer=setTimeout(()=>{
    if(registerTask!==task) return;
    registerMessage=logout?'退出请求已超时，请只读刷新状态，不会自动重试。':'注册请求已超时，请只读刷新状态后重试。';
    stopRegisterWait(); updateRegister();
  },30000);
  let refresh=false;
  try{
    const request=fetch('/api/'+task.op,{method:'POST',credentials:'same-origin',cache:'no-store',
      headers:{'Content-Type':'application/json'},body,signal:controller.signal})
      .then(async r=>r.ok?await r.json():{ok:false});
    key='';
    const r=await Promise.race([request,cancelled]);
    if(my!==registerGeneration||!r||controller.signal.aborted) return;
    if(!r.ok||!r.registration){
      registerMessage=!logout&&typeof r.error==='string'&&(r.error.includes('接入码临时文件清理失败')||r.error.includes('接入码临时文件写入失败且清理失败'))
        ?'接入码临时文件清理失败，请检查临时目录中的 tailscalezh-auth 文件。':(logout?'退出请求失败，请刷新状态，不会自动重试。':'注册请求失败，请刷新状态后重试。');
      return;
    }
    const reg=r.registration;
    if(logout){
      if(reg.backend!=='NeedsLogin'){
        registerMessage='退出返回状态未知，请只读刷新状态。'; return;
      }
      ++headerToken;
      statusCache={backend:'NeedsLogin',server:reg.server,version:statusCache.version,self:{},peers:[]};
      registerAuthURL=''; $('#registerKey').value='';
      registerMessage='已退出登录。请确认目标服务器后手动注册。';
      refresh=true;
    }else{
      if(!['Running','Stopped','NeedsLogin','NeedsMachineAuth'].includes(reg.backend)){
        registerMessage='注册返回状态未知，请刷新状态。'; return;
      }
      ++headerToken;
      statusCache={...statusCache,backend:reg.backend,server:reg.server,authURL:reg.authURL};
      registerAuthURL=reg.backend==='NeedsLogin'?allowedAuthURL(reg.authURL):'';
      registerMessage=reg.backend==='NeedsLogin'?'请在系统浏览器完成登录，然后返回本页。':'';
      if(['NeedsLogin','NeedsMachineAuth'].includes(reg.backend)) startRegisterPoll();
    }
    registerNeedsRefresh=false;
  }catch(e){
    if(my===registerGeneration&&!controller.signal.aborted) registerMessage=logout?'退出请求失败，请刷新状态，不会自动重试。':'注册请求失败，请刷新状态后重试。';
  }finally{
    key=''; clearTimeout(timer);
    if(registerTask===task){ ++headerToken; registerTask=null; connBusy=false; $('#cbBtn').disabled=svcBusy; refreshSvc(); }
    if(my===registerGeneration){
      if(statusCache) renderHeader(statusCache); updateRegister();
      if(refresh) await loadHeader(()=>my===registerGeneration&&curTab==='register'&&!document.hidden);
    }
  }
}
document.addEventListener('visibilitychange',()=>{
  if(document.hidden){ stopRegisterWait(); if($('#registerKey')) $('#registerKey').value=''; }
  else if(curTab==='register'){ loadHeader(()=>curTab==='register'&&!document.hidden); }
});

// 顶部状态条 + 副标题
async function loadHeader(valid=()=>true){
  const my=++headerToken;
  const r=await api("status");
  if(my!==headerToken||!valid()) return null;
  if(!r.ok||!r.status){
    statusCache=null;
    if(registerTask) stopRegisterWait();
    registerAuthURL=''; updateRegister();
    $("#cbDot").className="bigdot off";
    refreshSvc();
    $("#hdr").textContent="依赖 tailscale：Ver 读取失败";
    $("#cbState").textContent="读取失败";
    $("#cbMeta").textContent=r.error||"";
    // 失败时不锁死：给「重试状态」出路
    $("#cbBtn").disabled=connBusy||svcBusy; $("#cbBtn").textContent="重试状态";
    $("#cbBtn").className="bigbtn connect";
    return null;
  }
  r.status.peers=r.status.peers||[];
  statusCache=r.status;
  const s=r.status;
  if(registerTask&&((registerTask.op==='register'&&(s.backend!=='NeedsLogin'||
       (verifiedServer(s.server)!==registerTask.actualServer&&verifiedServer(s.server)!==registerTask.server)))||
     (registerTask.op==='logout'&&verifiedServer(s.server)!==registerTask.expectedServer))) stopRegisterWait();
  if(!registerTask) registerNeedsRefresh=false;
  if(s.backend==='NeedsLogin'){
    registerAuthURL=allowedAuthURL(s.authURL);
  }else{
    registerAuthURL=''; registerMessage='';
  }
  if(!['NeedsLogin','NeedsMachineAuth'].includes(s.backend)){
    clearTimeout(registerPoll); registerPoll=0; registerDeadline=0;
    const old=$('#loginNotice'); if(old) old.remove();
  }
  updateRegister();
  renderHeader(s);
  refreshSvc();
  return s;
}
function renderHeader(s){
  const running=s.backend==="Running";
  $("#hdr").textContent="依赖 tailscale：Ver "+(s.version||"未知");

  $("#cbDot").className="bigdot "+(running?"on":"off");
  let meta="Tailnet IP "+(s.self.ip||"—");
  if(running&&s.relay) meta+="  ·  归属中继 "+s.relay;
  $("#cbMeta").textContent=meta;

  const btn=$("#cbBtn");
  btn.disabled=connBusy||svcBusy;
  $("#cbState").textContent=running?("已连接 · "+s.self.host):backendText(s.backend);
  if(running){ btn.textContent="断开连接"; btn.className="bigbtn disconnect"; }
  else if(s.backend==="NeedsLogin"){ $("#cbState").textContent="未登录"; btn.textContent="去登录"; btn.className="bigbtn connect"; }
  else { btn.textContent="连接网络"; btn.className="bigbtn connect"; }
}

// 后台服务状态 + 控制按钮（只有 启动/停止；「重启」= 停止再启动，已去掉）
const SVC_TEXT={running:"运行中",stopped:"已停止",notinstalled:"未安装",starting:"启动中…",stopping:"停止中…",unknown:"状态未知"};
let svcStopArmed=false, svcStopTimer=0;
function refreshSvc(){
  const my=++svcToken;
  api("svcstatus").then(r=>{
    if(my!==svcToken) return;
    const el=$("#svcState");
    if(!r.ok||!r.service){ el.textContent="检测失败"; el.className="svcstate unknown"; $("#svcStart").disabled=true; $("#svcStop").disabled=true; return; }
    const s=r.service;
    el.textContent=SVC_TEXT[s.state]||s.state;
    el.className="svcstate "+s.state;
    const canAct=s.installed&&!svcBusy&&!connBusy&&!registerNeedsRefresh&&(s.state==='running'||s.state==='stopped');
    $("#svcStart").disabled=!canAct||s.running;
    $("#svcStop").disabled=!canAct||!s.running;
  });
}

// 停止服务：两步确认（第一次变红字"再次点击确认"，3 秒内再点才真正停），比 confirm() 克制
function svcStopArm(){
  if(svcBusy||connBusy||registerNeedsRefresh) return;
  const btn=$("#svcStop");
  if(!svcStopArmed){
    svcStopArmed=true;
    btn.textContent="确认停止"; btn.style.color="#dc2626"; btn.style.borderColor="#dc2626";
    svcStopTimer=setTimeout(svcStopReset,3000);
    return;
  }
  svcStopReset();
  svcDoStop();
}
function svcStopReset(){
  svcStopArmed=false; clearTimeout(svcStopTimer);
  const btn=$("#svcStop"); btn.textContent="停止"; btn.style.color=""; btn.style.borderColor="";
}
async function svcDoStop(){
  if(svcBusy||connBusy||registerNeedsRefresh) return;
  ++svcToken;
  svcBusy=true; $("#cbBtn").disabled=true; $("#svcStart").disabled=true;
  const btn=$("#svcStop"); btn.disabled=true; $("#svcState").textContent="正在停止…";
  const r=await api("svcstop");
  if(!r.ok){ toast(friendlyErr(r.error)+"（停止服务需管理员权限，若弹出 UAC 请点「是」）","err"); }
  else { toast("后台服务已停止（VPN 已断开）","warn"); }
  svcBusy=false;
  await loadHeader();
}

async function svcStart(){
  if(svcBusy||connBusy||registerNeedsRefresh) return;
  ++svcToken;
  svcBusy=true; $("#cbBtn").disabled=true; $("#svcStop").disabled=true;
  const btn=$("#svcStart"); btn.disabled=true; $("#svcState").textContent="正在启动…";
  const r=await api("svcstart");
  if(!r.ok){ toast(friendlyErr(r.error)+"（启动服务需管理员权限，若弹出 UAC 请点「是」）","err"); }
  else { toast("后台服务已启动","ok"); }
  svcBusy=false;
  await loadHeader();
}

function renderNodes(s){
  const peers=s.peers||[];
  let h='<div class="row">';
  h+='<button class="btn ghost" title="重新读取全网节点和连接状态" onclick="showTab(\'nodes\')">刷新</button>';
  h+='<span class="muted" style="margin:0">共 '+(peers.length+1)+' 个节点</span>';
  h+='</div>';
  h+='<table><thead><tr><th>节点</th><th>Tailnet IP</th><th>系统</th><th>状态</th><th>连接方式</th></tr></thead><tbody>';
  const rows=[{p:s.self,self:true}].concat(peers.map(p=>({p:p,self:false})));
  for(const {p,self} of rows){
    h+='<tr class="'+(self?'self':'')+'">';
    h+='<td class="host">'+stateDot(p.online)+' '+esc(p.host)+(self?' <span class="badge relay">本机</span>':'')+
       (p.exit?' <span class="badge exit">出口</span>':'')+'</td>';
    h+='<td>'+(p.ip?esc(p.ip):'<span class="mutecell">—</span>')+'</td>';
    h+='<td>'+esc(p.os)+'</td>';
    h+='<td>'+(p.online?'🟢 在线':'⚪ 离线')+'</td>';
    h+='<td>'+connBadge(p.conn)+'</td>';
    h+='</tr>';
  }
  h+='</tbody></table>';
  h+='<div class="muted">⚡ 直连=节点间点对点直通；🔀 经中继=流量经中继服务器转发（看「网络体检」里的中继延迟）。</div>';
  return h;
}

// ---- 网络体检：友好化 ----
function friendlyNetcheck(text){
  text=String(text||'');
  // 截取 Report: 之后的部分，去掉上面的 portmap 噪声
  const idx=text.indexOf('Report:');
  const rep=idx>=0?text.slice(idx):text;
  const get=(re)=>{const m=rep.match(re);return m?m[1].trim():'';};
  const udp=get(/\*\s*UDP:\s*(\w+)/);
  const ipv4=get(/\*\s*IPv4:\s*([^*\n]+)/);
  const ipv6=get(/\*\s*IPv6:\s*([^*\n]+)/);
  const portmap=get(/\*\s*PortMapping:\s*([^*\n]+)/);
  const nearest=get(/\*\s*Nearest DERP:\s*([^*\n]+)/);

  let h='<div class="friendly"><div class="fr-title">网络体检结果</div><div class="metrics">';
  // UDP 打洞
  const udpOk=udp==='true';
  h+='<div class="metric"><div class="k">UDP 打洞</div><div class="v '+(udpOk?'good':'warn')+'">'+(!udp?'未知':(udpOk?'✔ 支持':'✘ 不支持'))+'</div></div>';
  // IPv4
  const v4ok=/^yes/i.test(ipv4);
  h+='<div class="metric"><div class="k">IPv4</div><div class="v '+(v4ok?'good':'warn')+'">'+(!ipv4?'未知':(v4ok?'✔ 可用':'⚠ 受限'))+'</div></div>';
  // IPv6
  const v6ok=/^yes/i.test(ipv6);
  h+='<div class="metric"><div class="k">IPv6</div><div class="v '+(v6ok?'good':'warn')+'">'+(!ipv6?'未知':(v6ok?'✔ 可用':'⚠ 不可用'))+'</div></div>';
  // 端口映射
  if(portmap) h+='<div class="metric"><div class="k">端口映射</div><div class="v">'+esc(portmap)+'</div></div>';
  h+='</div>';
  // 最近中继
  if(nearest) h+='<div class="muted" style="margin-top:10px">离你最近的中继：<b style="color:#4338ca">'+esc(nearest)+'</b></div>';
  h+='</div>';

  // 中继延迟列表
  const lat=readdirDERP(rep);
  if(lat.length){
    h+='<div class="friendly"><div class="fr-title">各中继节点延迟（越低越好）</div>';
    h+='<table><thead><tr><th>中继</th><th>延迟</th><th>位置</th></tr></thead><tbody>';
    for(const d of lat){
      const cls=d.ms<=50?'good':(d.ms<=150?'warn':'bad');
      h+='<tr><td><span class="badge relay">'+esc(d.name)+'</span></td>'+
         '<td class="v '+cls+'" style="font-weight:600">'+d.ms+' ms</td>'+
         '<td class="mutecell">'+esc(d.loc)+'</td></tr>';
    }
    h+='</tbody></table></div>';
  }
  return h;
}
function readdirDERP(rep){
  const out=[];const re=/-\s*(\w+):\s*([\d.]+)ms\s*(?:\(([^)]*)\))?/g;let m;
  while((m=re.exec(rep))){ out.push({name:m[1],ms:parseFloat(m[2]),loc:(m[3]||'').trim()}); }
  return out;
}

// ---- 连接测试：友好化 ----
// 注意：tailscale ping 即使收到 pong，若未建立直连（走 DERP 中继）也会 exit 1 并输出
// "direct connection not established"，此时 pong 文本可能落在 error 字段。故 text/err 都要扫。
function friendlyPing(text,err){
  const all=(text||'')+'\n'+(err||'');
  // 展示最后一次 pong，反映打洞后的最终路径；DERP 与 peer-relay 均为中继。
  const re=/pong from\s+(\S+)\s*\(([^)]+)\)\s*via\s+(\S+)\s+in\s+(\d+(?:\.\d+)?)\s*(ms|s)\b/gi;
  let m,best=null;
  while((m=re.exec(all))){
    const relayed=/^(?:DERP|peer-relay)\(/i.test(m[3]);
    const ms=parseFloat(m[4])*(m[5].toLowerCase()==="s"?1000:1);
    best={host:m[1],ip:m[2],via:m[3],ms:ms,relayed:relayed};
  }
  if(best){
    const num=best.ms;
    const cls=num<=50?'good':(num<=150?'warn':'bad');
    let h='<div class="friendly"><div class="pingok">✅ 可达 <b>'+esc(best.host)+'</b>'+
      '<span class="ms">'+best.ms+' ms</span></div>';
    h+='<div class="muted" style="margin-top:8px">目标 '+esc(best.ip)+' · '+
       (best.relayed?('经中继转发（'+esc(best.via.replace(/^(?:DERP|peer-relay)\(|\)$/gi,''))+'）'):'⚡ 点对点直连');
    // 有 pong 但没直连 = 走中继兜底，不是失败，说明一句
    if(best.relayed && /direct connection not established/i.test(all)) h+=' · 未打洞成功，已自动走中继';
    h+='</div></div>';
    return h;
  }
  // 真失败：无 pong 且命中失败特征
  if(/no state|failed|timeout|timed out|cannot|无法|unreachable/i.test(all)){
    return '<div class="errbox">❌ 无法连通目标（可能离线或不可达）</div>';
  }
  return null; // 无法解析就退回原始
}

let tabToken=0;   // 切页令牌：每次切页自增，旧的异步结果回来后发现令牌变了就丢弃
async function showTab(tab, keepSub=false){
  setRegisterServer();
  stopRegisterWait();
  if($('#registerKey')) $('#registerKey').value='';
  registerAuthURL=''; registerMessage='';
  if(tab==='ping'){ tab='nodes'; curSubTab.nodes='speedtest'; }
  else if(tab==='exit'){ tab='net'; curSubTab.net='exit'; }
  else if(!keepSub){
    if(tab==='nodes') curSubTab.nodes='status';
    if(tab==='net') curSubTab.net='status';
    if(tab==='register') curSubTab.register='browser';
  }
  const my=++tabToken;   // 抢占令牌
  curTab=tab;
  document.querySelectorAll('.tab').forEach(t=>t.classList.toggle('active',t.dataset.tab===tab));
  const c=$("#content");
  // guard(): 异步回来后校验令牌，若期间又切了页则丢弃本次结果（避免慢页覆盖快页）
  const stale=()=>my!==tabToken;
  if(tab==='register'){
    c.innerHTML=renderRegister(); updateRegister();
    await loadHeader(()=>!stale()&&!document.hidden);
    if(!stale()) updateRegister();
  }else if(tab==='help'){
    c.innerHTML=renderHelp(statusCache);
    const s=await loadHeader();
    if(stale()) return;
    c.innerHTML=renderHelp(s);
  }else if(tab==='nodes'){
    // 全网节点：节点状态 + 节点测速
    if(curSubTab.nodes==='status'){
      c.innerHTML=renderSubTabs('nodes')+'<div id="subContent"><span class="loading">加载中…</span></div>';
      const s=await loadHeader();
      if(stale()) return;
      $('#subContent').innerHTML=s?renderNodes(s):'<div class="errbox">读取失败</div>';
    }else{  // speedtest
      c.innerHTML=renderSubTabs('nodes')+'<div id="subContent"></div>';
      const s=await loadHeader();
      if(stale()) return;
      if(!s){ $('#subContent').innerHTML='<div class="errbox">读取失败</div>'; return; }
      let opts='';
      for(const p of (s.peers||[])){ if(p.ip) opts+='<option value="'+esc(p.ip)+'">'+esc(p.host)+' ('+esc(p.ip)+')</option>'; }
      $('#subContent').innerHTML='<div class="row"><select id="pingTarget" title="选择要测试的设备">'+opts+'</select>'+
        '<button class="btn" id="pingBtn" title="向选中的设备发包，测延迟和连通" onclick="doPing()">开始测试</button></div>'+
        '<div id="pingOut"><div class="muted">'+(opts?'选择一个节点，点「开始测试」。':'暂无可测试节点。')+'</div></div>';
      $("#pingBtn").disabled=!opts;
    }
  }else if(tab==='net'){
    // 网络配置：本机状态 + 出口切换
    if(curSubTab.net==='status'){
      c.innerHTML=renderSubTabs('net')+'<div id="subContent"><span class="loading">正在体检，约几秒…</span></div>';
      const r=await api("netcheck");
      if(stale()) return;
      if(!r.ok){ $('#subContent').innerHTML='<div class="errbox">体检失败：'+esc(r.error)+'</div>'; return; }
      $('#subContent').innerHTML=friendlyNetcheck(r.text)+
        '<details class="raw"><summary>查看原始体检信息</summary><div class="rawbody"><pre>'+esc(r.text)+'</pre></div></details>';
    }else{  // exit
      c.innerHTML=renderSubTabs('net')+'<div id="subContent"><div id="exitNetwork"><span class="loading">读取中…</span></div><div id="exitRaw"></div></div>';
      const s=await loadHeader();
      if(stale()) return;
      if(!s){ $('#exitNetwork').innerHTML='<div class="errbox">读取失败，请切回全网节点重试。</div>'; return; }
      let h='';
      // 1. 当前出口状态
      const cur=(s&&s.peers.find(p=>p.exit))||null;
      h+='<div class="friendly"><div class="fr-title">当前出口</div>';
      if(cur){
        h+='<div class="pingok"><b>'+esc(cur.host)+'</b>（'+esc(cur.ip)+'）'+
           '<span class="muted" style="font-weight:400;margin-left:8px">本机所有流量经它转发</span></div>'+
           '<div class="warnbox" style="margin-top:8px">它掉线 = 你断网。用完请关闭。</div>';
      } else {
        h+='<div class="muted" style="margin:0">未启用（流量走本机直连，最稳定）</div>';
      }
      h+='</div>';
      // 2. 切换出口
      h+='<div class="row"><select id="exitSel" title="选择出口节点，关闭表示不使用出口" style="min-width:240px"><option value="">（关闭出口节点）</option>';
      if(s) for(const p of s.peers){ if((p.exitOpt||p.exit)&&p.ip) h+='<option value="'+esc(p.ip)+'"'+(cur&&p.ip===cur.ip?' selected':'')+'>'+esc(p.host)+' ('+esc(p.ip)+')</option>'; }
      h+='</select><button class="btn" id="exitApply" title="应用所选出口；选择「关闭出口节点」并应用可停用" onclick="doExit()">应用</button></div>';
      h+='<div class="muted" style="margin:4px 0 14px">切换后本机 IP 变为出口节点 IP；节点离线会导致断网。</div>';
      $('#exitNetwork').innerHTML=h;
      const r=await api("exitlist");
      if(stale()) return;
      // 3. 原始列表折叠
      $('#exitRaw').innerHTML='<details class="raw"><summary>查看出口节点原始列表</summary><div class="rawbody"><pre>'+
         (r.ok?esc(r.text):esc(r.error))+'</pre></div></details>';
    }
  }else if(tab==='prefs'){
    // 参数配置：DNS + LAN + 自启动
    c.innerHTML=renderPrefs();
    bindPrefSwitches(my);
    bindAutostart(my);
  }
}

// 渲染子 Tab 导航
function renderSubTabs(parentTab){
  let h='<div class="subtabs">';
  if(parentTab==='nodes'){
    h+='<button class="subtab'+(curSubTab.nodes==='status'?' active':'')+'" title="查看节点在线状态与连接方式" onclick="switchSubTab(\'nodes\',\'status\')">节点状态</button>';
    h+='<button class="subtab'+(curSubTab.nodes==='speedtest'?' active':'')+'" title="测试到选中节点的延迟和连通性" onclick="switchSubTab(\'nodes\',\'speedtest\')">节点测速</button>';
  }else if(parentTab==='net'){
    h+='<button class="subtab'+(curSubTab.net==='status'?' active':'')+'" title="检测本机 UDP、IPv4/IPv6 与中继延迟" onclick="switchSubTab(\'net\',\'status\')">本机状态</button>';
    h+='<button class="subtab'+(curSubTab.net==='exit'?' active':'')+'" title="查看并切换当前出口节点" onclick="switchSubTab(\'net\',\'exit\')">出口切换</button>';
  }else if(parentTab==='register'){
    h+='<button class="subtab'+(curSubTab.register==='browser'?' active':'')+'" title="打开系统浏览器完成账号登录授权" onclick="switchSubTab(\'register\',\'browser\')">浏览器注册</button>';
    h+='<button class="subtab'+(curSubTab.register==='authkey'?' active':'')+'" title="使用服务器端预生成的接入码注册" onclick="switchSubTab(\'register\',\'authkey\')">接入码注册</button>';
  }
  h+='</div>';
  return h;
}

// 切换子 Tab
async function switchSubTab(parentTab,subTab){
  curSubTab[parentTab]=subTab;
  await showTab(parentTab,true);
}

async function doPing(){
  const t=$("#pingTarget"), b=$("#pingBtn"), out=$("#pingOut");
  const target=t.value;
  if(!target) return;
  t.disabled=true; b.disabled=true; b.textContent="测试中…";
  out.innerHTML='<span class="loading">正在测试到 '+esc(target)+' 的连通性…</span>';
  const r=await api("ping",target);
  // 有 pong 就算成功（哪怕 exit 1 走了中继），text/error 都可能含 pong，一起解析
  const friendly=friendlyPing(r.text,r.error);
  if(friendly){
    out.innerHTML=friendly+
      '<details class="raw"><summary>查看原始测试输出</summary><div class="rawbody"><pre>'+
      esc((r.text||'')+(r.error?('\n'+r.error):''))+'</pre></div></details>';
  }else{
    out.innerHTML='<div class="errbox">❌ 测试失败：'+esc(friendlyErr(r.error||r.text||'未知原因'))+'</div>'+
      '<details class="raw"><summary>查看原始测试输出</summary><div class="rawbody"><pre>'+
      esc((r.text||'')+(r.error?('\n'+r.error):''))+'</pre></div></details>';
  }
  t.disabled=false; b.disabled=false; b.textContent="开始测试";
}

// 出口切换：一键生效（页面已有风险横幅 + 文案说明，不再加二次确认）
async function doExit(){
  if(connBusy||svcBusy||registerNeedsRefresh) return;
  const btn=$("#exitApply"), sel=$("#exitSel");
  const target=sel.value, my=tabToken;
  connBusy=true; ++headerToken;
  $('#cbBtn').disabled=true; $('#svcStart').disabled=true; $('#svcStop').disabled=true; updateRegister();
  sel.disabled=true;
  btn.disabled=true; btn.textContent="切换中…";
  let r;
  try{ r=await api("exitset",target); }
  finally{
    connBusy=false; ++headerToken;
    if(my===tabToken){ sel.disabled=false; btn.disabled=false; btn.textContent="应用"; }
    if(statusCache) renderHeader(statusCache); refreshSvc(); updateRegister();
  }
  if(r.ok){
    toast(target?"已启用出口 "+target+"（它掉线=断网）":"已关闭出口节点","ok");
    await loadHeader();
  } else { toast(friendlyErr(r.error),"err"); }
  if(my===tabToken) showTab('exit');
}

// 开关回显 + 即时生效（点=立刻 set，成功出 toast，失败回弹勾选）
async function bindPrefSwitches(my){
  const swD=$("#swDNS"), swL=$("#swLAN");
  // 如果两个开关都不存在，直接返回
  if(!swD&&!swL) return;
  const r=await api("prefs");
  if(my!==tabToken) return;
  if(r.ok&&r.pref){
    if(swD){ swD.checked=r.pref.acceptDns; swD.disabled=false; }
    if(swL){ swL.checked=r.pref.allowLanAccess; swL.disabled=false; }
  }else{
    toast("读取偏好失败："+(r.error||""),"err");
    if(swD) swD.disabled=true;
    if(swL) swL.disabled=true;
    return;
  }
  const wire=(sw,which,label)=>{
    if(!sw) return;
    sw.addEventListener("change",async()=>{
      const on=sw.checked;
      const current=$(which==='dns'?'#swDNS':'#swLAN');
      if(my!==tabToken||sw!==current) return;
      if(sw.disabled||connBusy||svcBusy||registerNeedsRefresh){ sw.checked=!on; return; }
      connBusy=true; ++headerToken;
      $('#cbBtn').disabled=true; $('#svcStart').disabled=true; $('#svcStop').disabled=true; updateRegister();
      sw.disabled=true;
      let res;
      try{ res=await api("prefsset",which+"="+(on?"1":"0")); }
      finally{
        connBusy=false; ++headerToken;
        if(statusCache) renderHeader(statusCache); refreshSvc(); updateRegister();
      }
      const currentAfter=$(which==='dns'?'#swDNS':'#swLAN');
      if(my!==tabToken||sw!==currentAfter) return;
      sw.disabled=false;
      if(res.ok){ toast(label+(on?" 已开启":" 已关闭"),"ok"); }
      else { toast(friendlyErr(res.error),"err"); sw.checked=!on; }
    });
  };
  wire(swD,"dns","DNS 走 Tailscale");
  wire(swL,"lan","允许访问本地网络");
}

async function bindAutostart(my){
  const sw=$('#swAutostart');
  if(!sw) return;
  const valid=()=>my===tabToken&&sw===$('#swAutostart');
  const hasState=r=>r.ok&&r.autostart&&typeof r.autostart.enabled==='boolean';
  const r=await api('autostart');
  if(!valid()) return;
  if(!hasState(r)){
    toast('读取开机自启动失败：'+(r.error||'返回状态无效'),'err'); return;
  }
  let enabled=r.autostart.enabled;
  sw.checked=enabled; sw.disabled=false;
  sw.addEventListener('change',async()=>{
    if(!valid()||sw.disabled) return;
    const on=sw.checked;
    sw.disabled=true;
    const res=await api('autostartset',on?'1':'0');
    if(!valid()) return;
    if(!res.ok||!hasState(res)){
      toast('设置开机自启动失败：'+(res.error||'返回状态无效'),'err');
      sw.checked=enabled; sw.disabled=false; return;
    }
    enabled=res.autostart.enabled;
    sw.checked=enabled; sw.disabled=false;
    toast('开机自启动已'+(enabled?'开启':'关闭'), 'ok');
  });
}

async function toggleConn(){
  if(connBusy||svcBusy) return;
  if(!statusCache||registerNeedsRefresh){ await loadHeader(); return; }
  if(['NeedsLogin','NeedsMachineAuth'].includes(statusCache.backend)){ await showTab('register'); return; }
  connBusy=true;
  ++headerToken;
  const s=statusCache;
  const running=s&&s.backend==="Running";
  const btn=$("#cbBtn");
  btn.disabled=true; btn.textContent=running?"正在断开…":"正在连接…";
  let r;
  try{ r=await api(running?"disconnect":"connect"); }
  finally{ connBusy=false; btn.disabled=svcBusy; }
  if(!running&&r.status&&['NeedsLogin','NeedsMachineAuth'].includes(r.status.backend)){
    statusCache={...statusCache,...r.status};
    await showTab('register'); return;
  }
  if(!r.ok){ toast(friendlyErr(r.error)+"（原始："+(r.error||"")+"）","err"); }
  await loadHeader();
  if(curTab==='nodes') showTab('nodes');
}

document.querySelectorAll('.tab').forEach(t=>t.addEventListener('click',()=>showTab(t.dataset.tab)));
showTab('nodes');
</script>
</body>
</html>`
