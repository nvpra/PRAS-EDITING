const $=id=>document.getElementById(id);
const state={media:[],selected:null,title:"",deferred:null};
const player=$("player");
function render(){
 $("empty").hidden=state.media.length>0;
 $("player").hidden=state.media.length===0;
 $("videoTrack").innerHTML="";$("audioTrack").innerHTML="";$("clipList").innerHTML="";
 state.media.forEach((m,i)=>{
  const el=document.createElement("button");el.className="clip"+(state.selected===i?" active":"");el.textContent=m.name;el.onclick=()=>select(i);(m.type.startsWith("audio/")?$("audioTrack"):$("videoTrack")).append(el);
  const row=document.createElement("div");row.className="clip-row";const name=document.createElement("span");name.textContent=(i+1)+". "+m.name;const pick=document.createElement("button");pick.textContent="Pilih";pick.onclick=()=>select(i);const up=document.createElement("button");up.textContent="↑";up.disabled=i===0;up.onclick=()=>move(i,-1);const down=document.createElement("button");down.textContent="↓";down.disabled=i===state.media.length-1;down.onclick=()=>move(i,1);const del=document.createElement("button");del.textContent="Hapus";del.onclick=()=>remove(i);row.append(name,pick,up,down,del);$("clipList").append(row);
 });
 $("textTrack").innerHTML=state.title?'<div class="clip">Judul: '+escapeHtml(state.title)+'</div>':'<span class="small">Belum ada judul</span>';
 $("titleOverlay").textContent=state.title;
 $("exportBtn").disabled=state.media.length===0;
 $("projectStatus").textContent=state.media.length+" media · "+$("projectName").value+" · tersimpan sementara di browser.";
 if(state.selected!==null&&state.media[state.selected]){$("properties").textContent=state.media[state.selected].name+" · "+state.media[state.selected].type+" · "+formatSize(state.media[state.selected].file.size)}else{$("properties").textContent="Pilih klip di timeline untuk melihat detail."}
}
function escapeHtml(s){return s.replace(/[&<>"']/g,c=>({"&":"&amp;","<":"&lt;",">":"&gt;",'"':"&quot;","'":"&#39;"}[c]))}
function formatSize(n){return (n/1024/1024).toFixed(1)+" MB"}
function select(i){state.selected=i;const m=state.media[i];if(m.type.startsWith("video/")){player.src=m.url;player.load()}else if(m.type.startsWith("image/")){player.pause();player.removeAttribute("src");player.hidden=true;$("empty").hidden=true;$("preview").style.backgroundImage="url('"+m.url+"')";}render()}
function move(i,d){const j=i+d;[state.media[i],state.media[j]]=[state.media[j],state.media[i]];state.selected=j;render()}
function remove(i){URL.revokeObjectURL(state.media[i].url);state.media.splice(i,1);state.selected=state.media.length?0:null;if(state.selected!==null)select(state.selected);else{player.removeAttribute("src");render()}}
$("importBtn").onclick=()=>$("files").click();
$("files").onchange=e=>{[...e.target.files].forEach(file=>state.media.push({file,name:file.name,type:file.type,url:URL.createObjectURL(file)}));if(state.selected===null&&state.media.length)select(0);else render();e.target.value=""};
$("playBtn").onclick=()=>{if(player.paused)player.play().catch(()=>{});else player.pause()};
$("addTitleBtn").onclick=()=>{state.title=$("titleInput").value.trim()||"Judul Video";render()};
$("titleInput").oninput=e=>{state.title=e.target.value;$("titleOverlay").textContent=state.title;$("textTrack").innerHTML=state.title?'<div class="clip">Judul: '+escapeHtml(state.title)+'</div>':'<span class="small">Belum ada judul</span>'};
$("newBtn").onclick=()=>{if(!confirm("Mulai proyek baru? Daftar media saat ini akan dikosongkan."))return;state.media.forEach(m=>URL.revokeObjectURL(m.url));state.media=[];state.selected=null;state.title="";player.removeAttribute("src");$("titleInput").value="";render()};
$("saveConfig").onclick=()=>{$("aiStatus").textContent="Pengaturan digunakan untuk sesi browser ini."};
$("askAI").onclick=async()=>{
 const instruction=$("instruction").value.trim();if(!instruction){$("aiStatus").textContent="Tulis perintah edit terlebih dahulu.";return}
 const base=$("workerUrl").value.trim().replace(/\/$/,"");const token=$("apiToken").value.trim();if(!token){$("aiStatus").textContent="Masukkan API_TOKEN Worker. Jangan bagikan token kepada siapa pun.";return}
 $("askAI").disabled=true;$("aiStatus").textContent="AI sedang menyusun rencana...";
 try{
  const media=state.media.map((m,i)=>({id:String(i),name:m.name,type:m.type}));
  const res=await fetch(base+"/v1/edit-plan",{method:"POST",headers:{"Content-Type":"application/json","Authorization":"Bearer "+token},body:JSON.stringify({instruction,media,project:{name:$("projectName").value},preferences:{language:"id"}})});
  const data=await res.json();if(!res.ok)throw new Error(data.error||"HTTP "+res.status);
  $("plan").textContent=JSON.stringify(data.plan,null,2);$("aiStatus").textContent="Rencana berhasil dibuat. Belum diterapkan ke timeline.";
 }catch(err){$("aiStatus").textContent="Gagal: "+err.message}
 finally{$("askAI").disabled=false}
};
$("exportBtn").onclick=()=>alert("Ekspor MP4 belum tersedia pada versi awal. Engine render browser akan ditambahkan pada tahap berikutnya.");
if("serviceWorker" in navigator)window.addEventListener("load",()=>navigator.serviceWorker.register("./sw.js").catch(()=>{}));
window.addEventListener("beforeinstallprompt",e=>{e.preventDefault();state.deferred=e;$("installBtn").hidden=false});
$("installBtn").onclick=async()=>{if(!state.deferred)return;state.deferred.prompt();await state.deferred.userChoice;state.deferred=null;$("installBtn").hidden=true};
render();