const el=id=>document.getElementById(id),rupees=p=>new Intl.NumberFormat("en-IN",{style:"currency",currency:"INR"}).format(p/100);
let data={products:[],orders:[]},cart=new Map(),busy=false,role=null;
function node(tag,txt,cls){const n=document.createElement(tag);if(txt!==undefined)n.textContent=txt;if(cls)n.className=cls;return n}
function button(txt,fn,cls,disabled=false){const b=node("button",txt,cls);b.type="button";b.onclick=fn;b.disabled=disabled||busy;return b}
function notify(msg,error=false){el("notice").textContent=msg;el("notice").className=error?"error":""}
function showRole(value){
  role=value;el("login").hidden=!!role;el("dashboard").hidden=!role;el("logout").hidden=!role;el("adminpanel").hidden=role!=="admin";el("role").textContent=role?role.toUpperCase():"Local workspace";
  if(!role){cart.clear();data={products:[],orders:[]}}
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
  if(p){el("editform").elements.name.value=p.name;el("editform").elements.price.value=(p.pricePaise/100).toFixed(2)}
}
function render(){
  el("active").textContent=data.orders.filter(o=>o.status==="PLACED").length;el("units").textContent=data.products.reduce((a,p)=>a+p.stock,0);
  el("low").textContent=data.products.filter(p=>p.stock<=5).length;el("revenue").textContent=rupees(data.orders.filter(o=>o.status!=="CANCELLED").reduce((a,o)=>a+o.totalPaise,0));
  const q=el("search").value.trim().toLowerCase(),visible=data.products.filter(p=>p.name.toLowerCase().includes(q));
  el("productcount").textContent=visible.length+" / "+data.products.length+" products";el("products").replaceChildren();
  for(const p of visible){
    const row=node("tr");row.append(node("td",p.name),node("td",rupees(p.pricePaise)),node("td",p.stock,"stock "+(p.stock===0?"none":p.stock<=5?"low":"")));
    const td=node("td"),a=node("div",undefined,"actions");a.append(button("Add",()=>{cart.set(p.id,(cart.get(p.id)||0)+1);render()},undefined,(cart.get(p.id)||0)>=p.stock));
    if(role==="admin")a.append(button("Manage",()=>{el("modify").open=true;el("editid").value=p.id;el("restockid").value=p.id;readEdit();el("modify").scrollIntoView({block:"nearest",behavior:"smooth"})},"secondary"));
    td.append(a);row.append(td);el("products").append(row)
  }
  if(!visible.length){const r=node("tr"),cell=node("td","No matching products.","small");cell.colSpan=4;r.append(cell);el("products").append(r)}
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
    row.append(head,lines,amount,a);el("orders").append(row);
  }
}
async function reload(){try{await api("state");renderSelects()}catch(e){notify(e.message,true)}}
el("loginform").onsubmit=async e=>{e.preventDefault();const b=e.target.querySelector("button");b.disabled=true;el("loginmessage").textContent="Signing in...";try{const info=await request("login",Object.fromEntries(new FormData(e.target)));e.target.elements.password.value="";el("loginmessage").textContent="";showRole(info.role);await reload()}catch(err){el("loginmessage").textContent=err.message}finally{b.disabled=false}};
el("logout").onclick=async()=>{try{await request("logout",{});showRole(null);el("loginmessage").textContent="Signed out."}catch(e){notify(e.message,true)}};
el("search").oninput=render;el("statusfilter").onchange=render;el("editid").onchange=readEdit;
el("place").onclick=async()=>{const ok=await action("orders",Object.fromEntries(cart),"Order placed successfully.");if(ok){cart.clear();render()}};
el("refresh").onclick=reload;
for(const [id,path,msg] of [["addform","products","Product added."],["editform","edit","Product updated."],["restockform","restock","Stock updated."]]){
  el(id).onsubmit=async e=>{e.preventDefault();const ok=await action(path,Object.fromEntries(new FormData(e.target)),msg);if(ok){if(path==="products")e.target.reset();renderSelects()}}
}
function csvCell(value){let s=String(value);if(/^[=+\-@\t\r]/.test(s))s="'"+s;return '"'+s.replaceAll('"','""')+'"'}
el("export").onclick=()=>{const lines=[["Order ID","Status","Created","Item","Qty","Unit price INR","Order total INR"]];for(const o of data.orders)for(const l of o.items)lines.push([o.id,o.status,o.created,l.name,l.qty,l.pricePaise/100,o.totalPaise/100]);const csv=lines.map(row=>row.map(csvCell).join(",")).join("\r\n");const a=node("a"),url=URL.createObjectURL(new Blob([csv],{type:"text/csv;charset=utf-8"}));a.href=url;a.download="stockpilot-orders.csv";a.click();URL.revokeObjectURL(url)};
(async()=>{try{const s=await request("session");showRole(s.role);if(role)await reload()}catch(e){showRole(null);el("loginmessage").textContent=e.message}})();
