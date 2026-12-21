const el=id=>document.getElementById(id),rupees=p=>new Intl.NumberFormat("en-IN",{style:"currency",currency:"INR"}).format(p/100);
let data={products:[],orders:[]},cart=new Map(),busy=false,role=null,page=1,activeView="overview",movements=[];
function node(tag,txt,cls){const n=document.createElement(tag);if(txt!==undefined)n.textContent=txt;if(cls)n.className=cls;return n}
function button(txt,fn,cls,disabled=false){const b=node("button",txt,cls);b.type="button";b.onclick=fn;b.disabled=disabled||busy;return b}
function notify(msg,error=false){el("notice").textContent=msg;el("notice").className=error?"error":""}
function showRole(value){
  role=value;el("login").hidden=!!role;el("dashboard").hidden=!role;el("logout").hidden=!role;el("adminpanel").hidden=role!=="admin";el("role").textContent=role?role.toUpperCase():"Local workspace";
  for(const n of document.querySelectorAll("[data-admin]"))n.hidden=role!=="admin";
  if(!role){cart.clear();data={products:[],orders:[]};movements=[]}else navigate("overview");
}
async function request(path,params){
  const cfg=params?{method:"POST",body:new URLSearchParams(params)}:{};
  const res=await fetch("/api/"+path,cfg),body=await res.json();
  if(res.status===401&&path!=="login"){showRole(null);el("loginmessage").textContent="Your session ended. Sign in again."}
  if(!res.ok)throw Error(body.error||"Request failed.");return body;
}
async function api(path,params){data=await request(path,params);render()}
async function action(path,params,msg){
  if(busy)return false;busy=true;render();
  try{await api(path,params);notify(msg);return true}catch(e){notify(e.message,true);return false}finally{busy=false;if(role)render()}
}
function renderSelects(){
  if(role!=="admin")return;
  const oldEdit=el("editid").value,oldRestock=el("restockid").value;
  for(const id of ["editid","restockid"]){const s=el(id);s.replaceChildren();for(const p of data.products){const opt=node("option",p.name);opt.value=p.id;s.append(opt)}}
  if(data.products.some(p=>String(p.id)===oldEdit))el("editid").value=oldEdit;
  if(data.products.some(p=>String(p.id)===oldRestock))el("restockid").value=oldRestock;
  readEdit();
}
function readEdit(){
  const p=data.products.find(p=>String(p.id)===el("editid").value);
  if(p){el("editform").elements.name.value=p.name;el("editform").elements.price.value=(p.pricePaise/100).toFixed(2);el("metadataid").value=p.id;el("metadataform").elements.category.value=p.category;el("metadataform").elements.supplier.value=p.supplier;el("metadataform").elements.reorderPoint.value=p.reorderPoint}
}
function render(){
  el("active").textContent=data.orders.filter(o=>o.status==="PLACED").length;el("units").textContent=data.products.reduce((a,p)=>a+p.stock,0);
  el("low").textContent=data.products.filter(p=>p.stock<=p.reorderPoint).length;el("revenue").textContent=rupees(data.orders.filter(o=>o.status!=="CANCELLED").reduce((a,o)=>a+o.totalPaise,0));
  const previous=el("categoryFilter").value;el("categoryFilter").replaceChildren();let all=node("option","All categories");all.value="";el("categoryFilter").append(all);
  for(const category of [...new Set(data.products.map(p=>p.category))].sort()){const o=node("option",category);o.value=category;el("categoryFilter").append(o)}el("categoryFilter").value=[...el("categoryFilter").options].some(o=>o.value===previous)?previous:"";
  const q=el("search").value.trim().toLowerCase(),category=el("categoryFilter").value,stock=el("stockFilter").value,filtered=data.products.filter(p=>(p.name+" "+p.supplier+" SP-"+String(p.id).padStart(4,"0")).toLowerCase().includes(q)&&(!category||p.category===category)&&(stock==="all"||(stock==="low"&&p.stock<=p.reorderPoint)||(stock==="out"&&p.stock===0)));
  const pages=Math.max(1,Math.ceil(filtered.length/8));page=Math.max(1,Math.min(page,pages));const visible=filtered.slice((page-1)*8,page*8);el("pageLabel").textContent="Page "+page+" of "+pages;el("prevPage").disabled=page===1;el("nextPage").disabled=page===pages;
  el("productcount").textContent=filtered.length+" / "+data.products.length+" products";el("products").replaceChildren();
  for(const p of visible){
    const row=node("tr"),product=node("td");product.append(node("b",p.name),node("small","SP-"+String(p.id).padStart(4,"0")+" · "+p.supplier,"small"));row.append(product,node("td",p.category),node("td",rupees(p.pricePaise)),node("td",p.stock,"stock "+(p.stock===0?"none":p.stock<=p.reorderPoint?"low":"")));
    const td=node("td"),a=node("div",undefined,"actions");a.append(button("Add",()=>{cart.set(p.id,(cart.get(p.id)||0)+1);render()},undefined,(cart.get(p.id)||0)>=p.stock));
    if(role==="admin")a.append(button("Manage",()=>{el("modify").open=true;el("editid").value=p.id;el("restockid").value=p.id;readEdit();el("modify").scrollIntoView({block:"nearest",behavior:"smooth"})},"secondary"));
    td.append(a);row.append(td);el("products").append(row)
  }
  if(!visible.length){const r=node("tr"),cell=node("td","No matching products.","small");cell.colSpan=5;r.append(cell);el("products").append(r)}
  el("cart").replaceChildren();let total=0;
  for(const [id,qty] of cart){const p=data.products.find(p=>p.id===id);if(!p)continue;total+=p.pricePaise*qty;
    const row=node("div",undefined,"cartrow"),descr=node("div");descr.append(node("b",p.name),node("small",rupees(p.pricePaise)+" each"+(qty>p.stock?" · insufficient stock":"")));
    const input=node("input");input.type="number";input.className="qty";input.min=1;input.max=Math.max(1,p.stock);input.value=qty;input.disabled=busy;input.setAttribute("aria-label","Quantity for "+p.name);input.onchange=()=>{const n=Number(input.value);if(Number.isInteger(n)&&n>0&&n<=p.stock)cart.set(id,n);render()};
    row.append(descr,input,button("Remove",()=>{cart.delete(id);render()},"danger"));el("cart").append(row);
  }
  if(!cart.size)el("cart").append(node("p","Your order is empty.","small"));
  el("total").textContent=rupees(total);el("place").disabled=busy||!cart.size;
  el("orders").replaceChildren();const filter=el("statusfilter").value,orders=data.orders.filter(o=>filter==="ALL"||o.status===filter);
  if(!orders.length)el("orders").append(node("p","No matching orders.","small"));
  for(const o of [...orders].reverse()){
    const row=node("div",undefined,"order"),head=node("div");
    head.append(node("b","Order #"+String(o.id).padStart(4,"0")),node("p",new Date(o.created).toLocaleString(),"small"));
    const lines=node("div");for(const l of o.items)lines.append(node("p",l.qty+" × "+l.name,"small"));
    const amount=node("div");amount.append(node("b",rupees(o.totalPaise)),node("p",o.status,"status "+o.status.toLowerCase()));
    const a=node("div",undefined,"actions");if(o.status==="PLACED")a.append(button("Fulfill",()=>action("status",{id:o.id,status:"FULFILLED"},"Order fulfilled.")),button("Cancel",()=>action("status",{id:o.id,status:"CANCELLED"},"Order cancelled; stock restored."),"danger"));
    a.append(button("Order record",()=>invoice(o),"secondary"));row.append(head,lines,amount,a);el("orders").append(row);
  }
  renderAnalytics();
}
async function reload(){try{await api("state");renderSelects()}catch(e){notify(e.message,true)}}
el("loginform").onsubmit=async e=>{e.preventDefault();const b=e.target.querySelector("button");b.disabled=true;el("loginmessage").textContent="Signing in...";try{const info=await request("login",Object.fromEntries(new FormData(e.target)));e.target.elements.password.value="";el("loginmessage").textContent="";showRole(info.role);await reload()}catch(err){el("loginmessage").textContent=err.message}finally{b.disabled=false}};
el("logout").onclick=async()=>{try{await request("logout",{});showRole(null);el("loginmessage").textContent="Signed out."}catch(e){notify(e.message,true)}};
el("search").oninput=()=>{page=1;render()};el("categoryFilter").onchange=el("stockFilter").onchange=()=>{page=1;render()};el("prevPage").onclick=()=>{page--;render()};el("nextPage").onclick=()=>{page++;render()};el("statusfilter").onchange=render;el("editid").onchange=readEdit;
el("place").onclick=async()=>{const ok=await action("orders",Object.fromEntries(cart),"Order placed successfully.");if(ok){cart.clear();render();navigate("ordersView")}};
el("refresh").onclick=reload;
for(const [id,path,msg] of [["addform","products","Product added."],["editform","edit","Product updated."],["restockform","restock","Stock updated."],["metadataform","catalog","Catalog details updated."]]){
  el(id).onsubmit=async e=>{e.preventDefault();const ok=await action(path,Object.fromEntries(new FormData(e.target)),msg);if(ok){if(path==="products")e.target.reset();renderSelects()}}
}
function csvCell(value){let s=String(value);if(/^[=+\-@\t\r]/.test(s))s="'"+s;return '"'+s.replaceAll('"','""')+'"'}
el("export").onclick=()=>{const lines=[["Order ID","Status","Created","Item","Qty","Unit price INR","Order total INR"]];for(const o of data.orders)for(const l of o.items)lines.push([o.id,o.status,o.created,l.name,l.qty,l.pricePaise/100,o.totalPaise/100]);const csv=lines.map(row=>row.map(csvCell).join(",")).join("\r\n");const a=node("a"),url=URL.createObjectURL(new Blob([csv],{type:"text/csv;charset=utf-8"}));a.href=url;a.download="stockpilot-orders.csv";a.click();URL.revokeObjectURL(url)};

const views={overview:["Operations overview","Monitor stock availability, order pipeline and sales activity."],catalog:["Product catalog","Manage products, supplier details and inventory replenishment."],ordersView:["Orders & checkout","Review placed, fulfilled and cancelled orders."],suppliers:["Suppliers","Review inventory and catalog products by supplier."],movementsView:["Stock movements","Review recorded changes to your inventory."]};
function navigate(view){if(!views[view]||(!role))return;if(["suppliers","movementsView"].includes(view)&&role!=="admin")view="overview";activeView=view;for(const [id,title] of Object.entries(views)){el(id).hidden=id!==view;const b=document.querySelector('[data-view="'+id+'"]');b.classList.toggle("navactive",id===view)}el("viewTitle").textContent=views[view][0];el("viewDescription").textContent=views[view][1];el("viewCrumb").textContent="Workspace / "+views[view][0];if(view==="movementsView")loadMovements();window.scrollTo({top:0,behavior:"auto"})}
for(const b of document.querySelectorAll("[data-view]"))b.onclick=()=>navigate(b.dataset.view);for(const b of document.querySelectorAll("[data-jump]"))b.onclick=()=>navigate(b.dataset.jump);
function chart(root,values){root.replaceChildren();const max=Math.max(1,...values.map(v=>v[1]));for(const [label,value,display,color] of values){const row=node("div",undefined,"chartrow"),track=node("div",undefined,"track"),fill=node("div",undefined,"fill "+(color||""));fill.style.width=value/max*100+"%";track.append(fill);row.append(node("span",label),track,node("b",display));root.append(row)}if(!values.length)root.append(node("p","No recorded activity yet.","muted"))}
function renderAnalytics(){
 const statuses=["PLACED","FULFILLED","CANCELLED"];chart(el("orderChart"),statuses.map((s,i)=>{const count=data.orders.filter(o=>o.status===s).length;return [s.charAt(0)+s.slice(1).toLowerCase(),count,String(count),["","green","red"][i]]}));
 el("inventoryValue").textContent=rupees(data.products.reduce((sum,p)=>sum+p.stock*p.pricePaise,0));
 const groups=new Map();for(const p of data.products)groups.set(p.category,(groups.get(p.category)||0)+p.stock*p.pricePaise);chart(el("categoryChart"),[...groups].sort((a,b)=>b[1]-a[1]).slice(0,6).map(([k,v])=>[k,v,rupees(v)]));
 const alerts=el("alerts");alerts.replaceChildren();for(const p of data.products.filter(p=>p.stock<=p.reorderPoint).sort((a,b)=>a.stock-b.stock).slice(0,10)){const r=node("div",undefined,"alertrow"),left=node("div");left.append(node("b",p.name),node("small","Reorder threshold "+p.reorderPoint+" · "+p.supplier));r.append(left,node("b",p.stock+" left","stock "+(p.stock?"low":"none")));alerts.append(r)}if(!alerts.children.length)alerts.append(node("p","No stock alerts.","muted"));
 const counts=new Map();for(const o of data.orders.filter(o=>o.status==="FULFILLED"))for(const l of o.items)counts.set(l.name,(counts.get(l.name)||0)+l.qty);const top=el("topProducts");top.replaceChildren();for(const [name,qty] of [...counts].sort((a,b)=>b[1]-a[1]).slice(0,5)){const row=node("div",undefined,"alertrow");row.append(node("b",name),node("span",qty+" shipped","badge"));top.append(row)}if(!top.children.length)top.append(node("p","No fulfilled orders yet.","muted"));
 const sellers=new Map();for(const p of data.products){if(!sellers.has(p.supplier))sellers.set(p.supplier,[]);sellers.get(p.supplier).push(p)}const root=el("supplierCards");root.replaceChildren();for(const [name,products] of sellers){const card=node("article",undefined,"suppliercard");card.append(node("h3",name),node("p",products.length+" products · "+products.reduce((a,p)=>a+p.stock,0)+" units","muted"));for(const p of products){const row=node("div",undefined,"supplierrow"),desc=node("div");desc.append(node("b",p.name),node("small",p.category));row.append(desc,node("span",p.stock+(p.stock<=p.reorderPoint?" · reorder":""),"stock"));card.append(row)}root.append(card)}if(!root.children.length)root.append(node("p","No suppliers recorded.","muted"));
}
function saveFile(name,source,type){const url=URL.createObjectURL(new Blob([source],{type})),a=node("a");a.href=url;a.download=name;a.click();setTimeout(()=>URL.revokeObjectURL(url),1000)}
function invoice(o){const lines=["STOCKPILOT · DEMO ORDER RECORD","Order #"+String(o.id).padStart(4,"0"),"Created: "+new Date(o.created).toLocaleString(),"Status: "+o.status,"",...o.items.map(l=>l.qty+" x "+l.name+" @ "+rupees(l.pricePaise)+" = "+rupees(l.qty*l.pricePaise)),"","Total: "+rupees(o.totalPaise),"Simulated transaction only; no actual payment or tax invoice."];saveFile("StockPilot-order-"+o.id+".txt",lines.join("\r\n"),"text/plain;charset=utf-8")}
async function loadMovements(){if(role!=="admin")return;el("movementMessage").textContent="Loading transactional ledger…";try{movements=await request("movements");renderMovements()}catch(e){el("movementMessage").textContent=e.message}}
function renderMovements(){const q=el("movementSearch").value.toLowerCase().trim(),values=movements.filter(m=>(m.productName+" "+m.reason).toLowerCase().includes(q));const tbody=el("movementRows");tbody.replaceChildren();for(const m of values){const tr=node("tr");tr.append(node("td",m.productName),node("td",m.reason),node("td",(m.delta>0?"+":"")+m.delta,"stock "+(m.delta<0?"none":"")),node("td",m.stockAfter),node("td",new Date(m.created).toLocaleString()));tbody.append(tr)}el("movementMessage").textContent=values.length+" entries · up to 1,000 latest movements (SQLite mode)."}
el("reloadMovements").onclick=loadMovements;el("movementSearch").oninput=renderMovements;
el("exportMovements").onclick=()=>{const lines=[["ID","Product","Movement","Delta","Balance","Created"],...movements.map(m=>[m.id,m.productName,m.reason,m.delta,m.stockAfter,m.created])];saveFile("stockpilot-movements.csv",lines.map(r=>r.map(csvCell).join(",")).join("\r\n"),"text/csv;charset=utf-8")};
(async()=>{try{const s=await request("session");showRole(s.role);if(role)await reload()}catch(e){showRole(null);el("loginmessage").textContent=e.message}})();
