package main

// ---- 嵌入式图形界面（WebView2 渲染，蓝色系浅色主题，配品牌盾牌图标）----
const indexHTML = `<!DOCTYPE html>
<html lang="zh-CN">
<head>
<meta charset="utf-8">
<title>__APP_NAME__ / __APP_NAME_EN__</title>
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
  .bigbtn:disabled{opacity:.6;cursor:wait}

  .tabs{display:flex;gap:6px;margin-bottom:14px}
  .tab{background:#fff;border:1px solid #e2e8f0;color:#475569;border-radius:9px;
       padding:8px 15px;cursor:pointer;font-size:13px;user-select:none;transition:.15s}
  .tab:hover{border-color:#93c5fd;color:#2563eb}
  .tab.active{background:linear-gradient(135deg,#3b82f6,#4f46e5);color:#fff;border-color:transparent;font-weight:600}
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
  .btn:disabled{opacity:.6;cursor:wait}
  .btn.ghost{background:#fff;color:#475569;border:1px solid #e2e8f0}
  .btn.ghost:hover{border-color:#93c5fd;color:#2563eb;filter:none}
  select{background:#fff;color:#1e293b;border:1px solid #cbd5e1;border-radius:8px;
         padding:7px 10px;font-size:13px;margin-right:8px}
  select:disabled{opacity:.6;cursor:wait}

  /* 友好结果卡 */
  .friendly{background:#f8fafc;border:1px solid #eef2f7;border-radius:10px;padding:14px;margin-bottom:12px}
  .fr-title{font-size:13px;color:#64748b;margin-bottom:8px}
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
  .loading{color:#64748b}
  .errbox{background:#fef2f2;border:1px solid #fecaca;color:#b91c1c;border-radius:9px;padding:12px}
  .warnbox{background:#fffbeb;border:1px solid #fde68a;color:#92400e;border-radius:9px;padding:10px 12px;font-size:13px;line-height:1.6}
  .prow{padding:12px 0;border-bottom:1px solid #f1f5f9}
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
  <h1><span class="brand"><img id="brandIcon" src="/assets/logo.png" alt="TailscaleZH"></span>__APP_NAME__ <small style="font-size:12px;color:#64748b">__APP_NAME_EN__</small></h1>
  <div class="sub" id="hdr">主程序 v__APP_VERSION__ · Tailscale：读取中…</div>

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
    <div class="tab active" data-tab="nodes" title="查看网络里所有设备，谁在线、怎么连">🌐 全网节点</div>
    <div class="tab" data-tab="net" title="检测本机网络环境，评估直连条件">🩺 网络体检</div>
    <div class="tab" data-tab="ping" title="测试到某台设备的连通和延迟">🔗 连接测试</div>
    <div class="tab" data-tab="exit" title="让全部流量经某台设备出网，访问外网服务">🚪 出口节点</div>
    <div class="tab" data-tab="help" title="查看安装依赖、运行关系与各组件版本">📖 使用说明</div>
  </div>
  <div class="card" id="content"><span class="loading">加载中…</span></div>

  <div class="foot">© 2026 1TaxChina · MIT · 非 Tailscale 官方客户端 · <a href="__GITHUB_URL__" target="_blank" rel="noopener noreferrer" title="打开 TailscaleZH 的 GitHub 项目主页" onclick="return openProjectLink(event,this.href)">GitHub</a></div>

  <div id="toastHost"></div>

<script>
const appVersion=__APP_VERSION_JSON__;
const loginServer=__LOGIN_SERVER_JSON__;
const $=s=>document.querySelector(s);
let curTab='nodes';
let statusCache=null;
let headerToken=0, svcToken=0, connBusy=false, svcBusy=false;

// 发起请求：面板由本地 HTTP 服务托管，直接 fetch /api/<op>?arg=...
async function api(op,arg){
  try{
    const q=arg?('?arg='+encodeURIComponent(arg)):'';
    const mutation=['connect','disconnect','exitset','prefsset','svcstart','svcstop','svcrestart'].includes(op);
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
  return '<div class="friendly"><div class="fr-title">版本说明</div>'+
    '<div class="metrics"><div class="metric"><div class="k">主程序 · TailscaleZH</div><div class="v">v'+esc(appVersion)+'</div></div>'+
    '<div class="metric"><div class="k">Tailscale 后台程序</div><div class="v">'+backend+'</div></div></div>'+
    '<div class="muted">两个版本独立更新；Tailscale 版本取自当前后台，不是本工具版本。</div></div>'+
    '<div class="friendly"><div class="fr-title">安装依赖</div>'+
    '<p style="line-height:1.8">需要 Windows 10/11（64 位）、Microsoft Edge WebView2 Runtime，以及官方 Tailscale CLI、后台服务和虚拟网卡驱动。WebView2 用于显示面板，后台与驱动负责实际联网。</p>'+
    '<div class="warnbox" style="margin-top:10px">当前发行包已集成中文界面、管理与诊断功能，但未捆绑官方核心组件。首次使用仍需安装官方 Tailscale 和 WebView2（若系统尚未提供）。</div></div>'+
    '<div class="friendly"><div class="fr-title">实际运行关系</div>'+
    '<p style="line-height:1.8">本程序 → 官方 CLI → Tailscale 后台服务与驱动。运行不需要官方托盘 App，但仍依赖 CLI、后台服务、驱动和 WebView2；不能删除这些组件。</p>'+
    '<div class="muted">连接时启用无人值守模式，退出官方 App 或注销用户后，后台仍可工作。断开只停止 VPN 连接，不停止后台服务；关闭本窗口会收起到托盘。</div></div>'+
    '<div class="friendly"><div class="fr-title">使用顺序</div>'+
    '<p style="line-height:1.8">安装依赖 → 打开本程序 → 连接网络并完成登录 → 查看节点或测试连接。出口和 DNS 设置按需调整；没有当前链路证据时显示“待检测”。</p></div>';
}

// 顶部状态条 + 副标题
async function loadHeader(){
  const my=++headerToken;
  const r=await api("status");
  if(my!==headerToken) return null;
  if(!r.ok||!r.status){
    statusCache=null;
    $("#cbDot").className="bigdot off";
    refreshSvc();
    $("#hdr").textContent="主程序 v"+appVersion+" · Tailscale：读取失败";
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
  const running=s.backend==="Running";
  $("#hdr").innerHTML="主程序 v"+esc(appVersion)+" · Tailscale v"+esc(s.version||"未知");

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
  refreshSvc();   // 同步刷新后台服务状态
  return s;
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
    const canAct=s.installed&&!svcBusy&&!connBusy&&(s.state==='running'||s.state==='stopped');
    $("#svcStart").disabled=!canAct||s.running;
    $("#svcStop").disabled=!canAct||!s.running;
  });
}

// 停止服务：两步确认（第一次变红字“再次点击确认”，3 秒内再点才真正停），比 confirm() 克制
function svcStopArm(){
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
  if(svcBusy||connBusy) return;
  ++svcToken;
  svcBusy=true; $("#cbBtn").disabled=true; $("#svcStart").disabled=true;
  const btn=$("#svcStop"); btn.disabled=true; $("#svcState").textContent="正在停止…";
  const r=await api("svcstop");
  if(!r.ok){ toast(friendlyErr(r.error)+"（停止服务需管理员权限，若弹出 UAC 请点“是”）","err"); }
  else { toast("后台服务已停止（VPN 已断开）","warn"); }
  svcBusy=false;
  await loadHeader();
}

async function svcStart(){
  if(svcBusy||connBusy) return;
  ++svcToken;
  svcBusy=true; $("#cbBtn").disabled=true; $("#svcStop").disabled=true;
  const btn=$("#svcStart"); btn.disabled=true; $("#svcState").textContent="正在启动…";
  const r=await api("svcstart");
  if(!r.ok){ toast(friendlyErr(r.error)+"（启动服务需管理员权限，若弹出 UAC 请点“是”）","err"); }
  else { toast("后台服务已启动","ok"); }
  svcBusy=false;
  await loadHeader();
}

function renderNodes(s){
  let h='<div class="row">';
  h+='<button class="btn ghost" title="重新读取全网节点和连接状态" onclick="showTab(\'nodes\')">🔄 刷新</button>';
  h+='<span class="muted" style="margin:0">共 '+(s.peers.length+1)+' 个节点</span>';
  h+='</div>';
  h+='<table><thead><tr><th>节点</th><th>Tailnet IP</th><th>系统</th><th>状态</th><th>连接方式</th></tr></thead><tbody>';
  const rows=[{p:s.self,self:true}].concat(s.peers.map(p=>({p:p,self:false})));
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
  h+='<div class="muted">⚡ 直连=节点间点对点直通；🔀 经中继=流量经中继服务器转发（看“网络体检”里的中继延迟）。</div>';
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
async function showTab(tab){
  const my=++tabToken;   // 抢占令牌
  curTab=tab;
  document.querySelectorAll('.tab').forEach(t=>t.classList.toggle('active',t.dataset.tab===tab));
  const c=$("#content");
  // guard(): 异步回来后校验令牌，若期间又切了页则丢弃本次结果（避免慢页覆盖快页）
  const stale=()=>my!==tabToken;
  if(tab==='help'){
    c.innerHTML=renderHelp(statusCache);
    const s=await loadHeader();
    if(stale()) return;
    c.innerHTML=renderHelp(s);
  }else if(tab==='nodes'){
    c.innerHTML='<span class="loading">加载中…</span>';
    const s=await loadHeader();
    if(stale()) return;
    c.innerHTML=s?renderNodes(s):'<div class="errbox">读取失败</div>';
  }else if(tab==='net'){
    c.innerHTML='<span class="loading">正在体检，约几秒…</span>';
    const r=await api("netcheck");
    if(stale()) return;
    if(!r.ok){ c.innerHTML='<div class="errbox">体检失败：'+esc(r.error)+'</div>'; return; }
    c.innerHTML=friendlyNetcheck(r.text)+
      '<details class="raw"><summary>查看原始体检信息</summary><div class="rawbody"><pre>'+esc(r.text)+'</pre></div></details>';
  }else if(tab==='ping'){
    const s=await loadHeader();
    if(stale()) return;
    if(!s){ c.innerHTML='<div class="errbox">读取失败</div>'; return; }
    let opts='';
    for(const p of s.peers){ if(p.ip) opts+='<option value="'+esc(p.ip)+'">'+esc(p.host)+' ('+esc(p.ip)+')</option>'; }
    c.innerHTML='<div class="row"><select id="pingTarget" title="选择要测试的设备">'+opts+'</select>'+
      '<button class="btn" id="pingBtn" title="向选中的设备发包，测延迟和连通" onclick="doPing()">开始测试</button></div>'+
      '<div id="pingOut"><div class="muted">'+(opts?'选择一个节点，点“开始测试”。':'暂无可测试节点。')+'</div></div>';
    $("#pingBtn").disabled=!opts;
  }else if(tab==='exit'){
    const s=await loadHeader();
    if(stale()) return;
    c.innerHTML='<span class="loading">读取中…</span>';
    if(!s){ c.innerHTML='<div class="errbox">读取失败，请切回全网节点重试。</div>'; return; }
    const r=await api("exitlist");
    if(stale()) return;
    let h='';
    // 当前出口状态（简洁）
    const cur=(s&&s.peers.find(p=>p.exit))||null;
    h+='<div class="friendly"><div class="fr-title">当前出口</div>';
    if(cur){
      h+='<div class="pingok">🚪 <b>'+esc(cur.host)+'</b>（'+esc(cur.ip)+'）'+
         '<span class="muted" style="font-weight:400;margin-left:8px">本机所有流量经它转发</span></div>'+
         '<div class="warnbox" style="margin-top:8px">它掉线 = 你断网。用完请关闭。</div>';
    } else {
      h+='<div class="muted" style="margin:0">未启用（流量走本机直连，最稳定）</div>';
    }
    h+='</div>';
    // 切换
    h+='<div class="row"><select id="exitSel" title="选择出口节点，关闭表示不使用出口" style="min-width:240px"><option value="">（关闭出口节点）</option>';
    if(s) for(const p of s.peers){ if((p.exitOpt||p.exit)&&p.ip) h+='<option value="'+esc(p.ip)+'"'+(cur&&p.ip===cur.ip?' selected':'')+'>'+esc(p.host)+' ('+esc(p.ip)+')</option>'; }
    h+='</select><button class="btn" id="exitApply" title="应用所选出口；选择“关闭出口节点”并应用可停用" onclick="doExit()">应用</button></div>';
    h+='<div class="muted" style="margin:4px 0 14px">切到某台机器 = 你上网的 IP 变成它的 IP；它离线时出网可能中断；实际可达性由出口的网络与策略决定。</div>';

    // 相关设置（开关 + 作用域标注）——合并到本页，避免独立标签页分散。
    // 开关紧挨标题文字（同一行，跟随标题宽度），不再右对齐。
    h+='<div class="friendly"><div class="fr-title">相关设置（开关即生效）</div>'+
       '<div class="prow"><div class="phead"><span class="ptitle">DNS 走 Tailscale <span class="scope">全局</span></span>'+
       '<label class="switch"><input type="checkbox" id="swDNS" title="接受 Tailscale 管理后台配置的 DNS" aria-label="DNS 走 Tailscale" disabled><i></i></label></div>'+
       '<div class="pdesc">接受管理后台配置的 DNS（含 MagicDNS 或分流 DNS），不经出口也生效。主要影响域名解析，通常不改变下载带宽；错误或慢 DNS 会让网站打开慢或失败，不保证访问特定网站。</div></div>'+
       '<div class="prow"><div class="phead"><span class="ptitle">允许访问本地网络 <span class="scope">仅走出口时</span></span>'+
       '<label class="switch"><input type="checkbox" id="swLAN" title="使用出口节点时允许直连本地局域网" aria-label="允许访问本地网络" disabled><i></i></label></div>'+
       '<div class="pdesc">开启后，走出口时仍可直连你所在局域网（NAS/打印机等）。⚠ 安全项，按需开。</div></div>'+
       '</div>';

    // 原始列表折叠
    h+='<details class="raw"><summary>查看出口节点原始列表</summary><div class="rawbody"><pre>'+
       (r.ok?esc(r.text):esc(r.error))+'</pre></div></details>';
    c.innerHTML=h;
    bindPrefSwitches(my);
  }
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
  const btn=$("#exitApply"), sel=$("#exitSel");
  const target=sel.value, my=tabToken;
  sel.disabled=true;
  btn.disabled=true; btn.textContent="切换中…";
  const r=await api("exitset",target);
  sel.disabled=false; btn.disabled=false; btn.textContent="应用";
  if(r.ok){
    toast(target?"已启用出口 "+target+"（它掉线=断网）":"已关闭出口节点","ok");
    await loadHeader();
  } else { toast(friendlyErr(r.error),"err"); }
  if(my===tabToken) showTab('exit');
}

// 开关回显 + 即时生效（点=立刻 set，成功出 toast，失败回弹勾选）
async function bindPrefSwitches(my){
  const swD=$("#swDNS"), swL=$("#swLAN");
  const r=await api("prefs");
  if(my!==tabToken||!swD||!swL) return;
  if(r.ok&&r.pref){
    swD.checked=r.pref.acceptDns;
    swL.checked=r.pref.allowLanAccess;
    swD.disabled=false; swL.disabled=false;
  }else{
    toast("读取偏好失败："+(r.error||""),"err");
    swD.disabled=true; swL.disabled=true;
    return;
  }
  const wire=(sw,which,label)=>{
    sw.addEventListener("change",async()=>{
      const on=sw.checked;
      sw.disabled=true;
      const res=await api("prefsset",which+"="+(on?"1":"0"));
      sw.disabled=false;
      if(res.ok){ toast(label+(on?" 已开启":" 已关闭"),"ok"); }
      else { toast(friendlyErr(res.error),"err"); sw.checked=!on; }
    });
  };
  wire(swD,"dns","DNS 走 Tailscale");
  wire(swL,"lan","允许访问本地网络");
}

async function toggleConn(){
  if(connBusy||svcBusy) return;
  if(!statusCache){ await loadHeader(); return; }
  connBusy=true;
  ++headerToken;
  const s=statusCache;
  const running=s&&s.backend==="Running";
  const btn=$("#cbBtn");
  btn.disabled=true; btn.textContent=running?"正在断开…":"正在连接…";
  const r=await api(running?"disconnect":"connect");
  connBusy=false;
  // 登录链接经宿主桥打开；普通浏览器另开标签，不替换管理面板。
  if(!running && r.text){
    const m=r.text.match(/https:\/\/[^\s<>"']+/);
    let loginURL=null;
    if(m){ try{ const u=new URL(m[0]), server=new URL(loginServer); if(u.protocol==='https:'&&(u.host===server.host||u.host==='login.tailscale.com')&&!u.username&&!u.password) loginURL=u.href; }catch(e){} }
    if(loginURL){
      const old=$("#loginNotice"); if(old) old.remove();
      const div=document.createElement("div");
      div.id="loginNotice";
      div.className="warnbox"; div.style.marginBottom="12px";
      div.innerHTML="需要在浏览器完成登录：<a href='"+esc(loginURL)+"' target='_blank' rel='noopener noreferrer' style='color:#1d4ed8;font-weight:600'>点击打开登录页</a>"+
        "（登录完成后回到「全网节点」点「刷新」）。";
      div.querySelector("a").onclick=e=>{ if(window.openExternal){ e.preventDefault(); Promise.resolve(window.openExternal(loginURL)).catch(err=>toast("打开登录页失败："+err,"err")); } };
      const tabs=document.querySelector(".tabs");
      if(tabs) tabs.parentNode.insertBefore(div, tabs);
    }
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
