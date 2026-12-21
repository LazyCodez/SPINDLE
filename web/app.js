(() => {
const cfg=window.SPINDLE_CONFIG||{};
const ready=cfg.supabaseUrl&&!cfg.supabaseUrl.includes("YOUR_PROJECT")&&cfg.supabaseAnonKey&&!cfg.supabaseAnonKey.includes("YOUR_SUPABASE");
const client=ready?window.supabase.createClient(cfg.supabaseUrl,cfg.supabaseAnonKey):null;
const $=id=>document.getElementById(id);
let tracks=[],playlists=[],playlistTrackIds=new Set(),activePlaylistId=null,current=-1,mode="login",acoustidTimer=null,chromaprintPromise=null,playbackChannel=null,playbackUserId=null;
const audio=$("audio"),fmt=n=>Number.isFinite(n)?Math.floor(n/60)+":"+String(Math.floor(n%60)).padStart(2,"0"):"0:00";
const escapeHtml=s=>String(s??"").replace(/[&<>"']/g,c=>({"&":"&amp;","<":"&lt;",">":"&gt;",'"':"&quot;","'":"&#39;"}[c]));
function readEmbeddedTags(file){
 return new Promise(resolve=>{
  if(!window.jsmediatags?.read){resolve({});return}
  window.jsmediatags.read(file,{
   onSuccess:result=>{
    const tags=result?.tags||{};
    const clean=value=>typeof value==='string'?value.trim():Array.isArray(value)?value.join(', ').trim():'';
    resolve({title:clean(tags.title),artist:clean(tags.artist),album:clean(tags.album),picture:tags.picture||null});
   },
   onError:()=>resolve({})
  });
 });
}
async function compactArtwork(picture){
 if(!picture?.data?.length)return null;
 const bytes=picture.data instanceof Uint8Array?picture.data:new Uint8Array(picture.data);
 const blob=new Blob([bytes],{type:picture.format||'image/jpeg'});
 try{
  const bitmap=await createImageBitmap(blob);
  const scale=Math.min(1,420/Math.max(bitmap.width,bitmap.height));
  const canvas=document.createElement('canvas');
  canvas.width=Math.max(1,Math.round(bitmap.width*scale));
  canvas.height=Math.max(1,Math.round(bitmap.height*scale));
  const context=canvas.getContext('2d');
  context.drawImage(bitmap,0,0,canvas.width,canvas.height);
  bitmap.close();
  return canvas.toDataURL('image/jpeg',0.78);
 }catch(error){console.warn('SPINDLE: embedded artwork could not be decoded',error);return null}
}
function normalizeMusicText(value){
 return String(value||'').normalize('NFD').replace(/[\u0300-\u036f]/g,'').toLowerCase().replace(/&/g,' and ').replace(/[^a-z0-9]+/g,' ').trim();
}
async function findOnlineArtwork(track){
 const artist=normalizeMusicText(track.artist),title=normalizeMusicText(track.title),album=normalizeMusicText(track.album);
 if(!artist&&!title&&!album)return {url:null,diagnostic:"No artist, track title or album metadata was available for the artwork search."};
 const searches=[];
 if(artist&&album)searches.push({term:[track.artist,track.album].join(' '),entity:'album',label:'artist + album'});
 if(artist&&title)searches.push({term:[track.artist,track.title].join(' '),entity:'song',label:'artist + track'});
 if(album)searches.push({term:track.album,entity:'album',label:'album title'});
 if(title)searches.push({term:[track.artist,track.title].filter(Boolean).join(' '),entity:'song',label:'track title'});
 const tried=[];
 let best=null,bestScore=0,totalResults=0,lastError=null;
 for(const search of searches){
  try{
   const params=new URLSearchParams({term:search.term,media:'music',entity:search.entity,country:'gb',limit:'25'});
   const response=await fetch('https://itunes.apple.com/search?'+params);
   if(!response.ok){lastError='Apple catalogue returned HTTP '+response.status+' for '+search.label;tried.push(search.label+': HTTP '+response.status);continue}
   const data=await response.json(),results=data.results||[];
   totalResults+=results.length;
   tried.push(search.label+': '+results.length+' result(s)');
   for(const item of results){
    const itemArtist=normalizeMusicText(item.artistName);
    const itemTitle=normalizeMusicText(item.trackName);
    const itemAlbum=normalizeMusicText(item.collectionName||item.trackName);
    let score=0;
    if(artist&&itemArtist===artist)score+=5;
    else if(artist&&itemArtist&&(itemArtist.includes(artist)||artist.includes(itemArtist)))score+=2;
    if(title&&itemTitle===title)score+=5;
    else if(title&&itemTitle&&(itemTitle.includes(title)||title.includes(itemTitle)))score+=2;
    if(album&&itemAlbum===album)score+=5;
    else if(album&&itemAlbum&&(itemAlbum.includes(album)||album.includes(itemAlbum)))score+=2;
    if(search.entity==='album'&&item.wrapperType==='collection')score+=1;
    if(item.artworkUrl100&&score>bestScore){best=item;bestScore=score}
   }
   if(bestScore>=10)break;
  }catch(error){lastError=error?.message||String(error);tried.push(search.label+': request failed ('+lastError+')')}
 }
 if(best&&bestScore>=5){
  const url=best.artworkUrl100?.replace(/\d+x\d+bb/,'600x600bb')||best.artworkUrl100;
  if(url)return {url,diagnostic:'Found a catalogue match: '+(best.artistName||'Unknown artist')+' · '+(best.collectionName||best.trackName||'Unknown album')+' (match score '+bestScore+').' };
 }
 const candidate=best?(best.artistName+' · '+(best.collectionName||best.trackName)+' (score '+bestScore+')'):'no sufficiently close result';
 return {url:null,diagnostic:(lastError?'Artwork search error: '+lastError+'. ':'No confident artwork match: '+candidate+'. ')+ 'Searches: '+(tried.join('; ')||'none')+'. Total catalogue results: '+totalResults+'.'};
}
function artworkUrlLoads(url){
 return new Promise(resolve=>{
  if(!url){resolve(false);return}
  const image=new Image();
  let settled=false;
  const finish=value=>{if(settled)return;settled=true;clearTimeout(timer);resolve(value)};
  const timer=setTimeout(()=>finish(false),8000);
  image.onload=()=>finish(image.naturalWidth>0&&image.naturalHeight>0);
  image.onerror=()=>finish(false);
  image.src=url;
 });
}
async function applyArtwork(file,track,diagnostics=null){
 if(track.cover_url&&await artworkUrlLoads(track.cover_url)){
  if(diagnostics)diagnostics.push((track.title||'Track')+': artwork already exists and loaded successfully.');
  return true;
 }
 const previousCover=track.cover_url;
 const tags=await readEmbeddedTags(file);
 let cover=null,source='';
 if(tags.picture){cover=await compactArtwork(tags.picture);if(cover)source='embedded artwork'}
 let online=null;
 if(!cover){online=await findOnlineArtwork(track);cover=online.url;if(cover)source='Apple catalogue'}
 if(!cover){
  const detail=online?.diagnostic||'No embedded artwork was found in the audio file.';
  if(diagnostics)diagnostics.push((track.title||'Track')+': artwork not found. '+(previousCover?'The previously saved cover URL also failed to load. ':'')+detail);
  console.info('SPINDLE artwork lookup:',track.title,detail);
  return false;
 }
 const {error}=await client.from('tracks').update({cover_url:cover}).eq('id',track.id);
 if(error){if(diagnostics)diagnostics.push((track.title||'Track')+': artwork found but could not be saved: '+error.message);throw error}
 track.cover_url=cover;
 if(diagnostics)diagnostics.push((track.title||'Track')+': artwork saved successfully using '+source+'.');
 render();
 if(current>=0&&tracks[current]?.id===track.id){const playerCover=document.querySelector('.now .cover');if(playerCover)playerCover.innerHTML='<img src="'+escapeHtml(cover)+'" alt="">'}
 console.info('SPINDLE artwork found for',track.title,'using',source);
 return true;
}
async function applyEmbeddedTags(file,track){
 const tags=await readEmbeddedTags(file);
 const updates={};
 if(tags.title)updates.title=tags.title;
 if(tags.artist)updates.artist=tags.artist;
 if(tags.album)updates.album=tags.album;
 if(!Object.keys(updates).length)return false;
 const {error}=await client.from('tracks').update(updates).eq('id',track.id);
 if(error)throw error;
 Object.assign(track,updates);
 render();
 return true;
}
async function acoustidCall(action){
 const {data,error}=await client.functions.invoke("acoustid-link",{body:{action}});
 if(error)throw new Error(error.message||"The AcoustID request failed.");
 if(data?.error)throw new Error(data.error);
 return data||{};
}

async function fingerprintAudio(file){
 if(!chromaprintPromise)chromaprintPromise=(async()=>{
  const url="./vendor/chromaprint/rusty_chromaprint_wasm.js";
  const mod=await import(url);
  if(typeof mod.default==="function")await mod.default();
  if(typeof mod.fingerprintFromSamples!=="function")throw new Error("The local Chromaprint module loaded but fingerprintFromSamples is missing.");
  console.info("SPINDLE: Chromaprint loaded from the local GitHub Pages bundle.");
  return mod;
 })().catch(error=>{
  chromaprintPromise=null;
  throw new Error("Could not load SPINDLE's locally hosted audio fingerprint engine: "+(error?.message||String(error)));
 });
 const chromaprint=await chromaprintPromise;
 const context=new AudioContext();
 let audioBuffer;
 try{audioBuffer=await context.decodeAudioData(await file.arrayBuffer())}
 finally{await context.close()}
 const channels=Math.min(audioBuffer.numberOfChannels,2);
 const samples=new Int16Array(audioBuffer.length*channels);
 const sourceChannels=Array.from({length:channels},(_,i)=>audioBuffer.getChannelData(i));
 for(let frame=0;frame<audioBuffer.length;frame++){
  for(let channel=0;channel<channels;channel++){
   const value=Math.max(-1,Math.min(1,sourceChannels[channel][frame]));
   samples[frame*channels+channel]=value<0?value*32768:value*32767;
  }
 }
 const result=chromaprint.fingerprintFromSamples(audioBuffer.sampleRate,channels,samples);
 if(!result?.compressed)throw new Error("Could not create an audio fingerprint.");
 return {fingerprint:result.compressed,duration:audioBuffer.duration};
}
async function identifyTrack(file,track,quiet=false,diagnostics=null){
 try{
  console.info("SPINDLE: creating fingerprint for",file.name);
  const {fingerprint,duration}=await fingerprintAudio(file);
  console.info("SPINDLE: fingerprint created; duration:",duration,"fingerprint length:",fingerprint.length);
  const {data,error}=await client.functions.invoke("acoustid-identify",{body:{fingerprint,duration}});
  if(error)throw new Error(error.message||"Music recognition request failed.");
  if(data?.error)throw new Error(data.error);
  if(!data?.matched){
   console.info("SPINDLE: AcoustID returned no match for",file.name,data);
   const d=data?.diagnostics;
   const detail=d
    ? (d.fingerprint_matched
      ? "Fingerprint matched (best score: "+Number(d.best_score).toFixed(3)+"), but no linked MusicBrainz recording was found after "+(d.track_id_lookup_attempts||0)+" track-ID lookup(s)."
      : "AcoustID returned "+d.result_count+" result(s); best score: "+(d.best_score===null?"none":Number(d.best_score).toFixed(3))+"; recordings: "+d.recording_count+"; minimum accepted score: "+d.minimum_score+".")
    : "AcoustID did not return a usable recording match.";
   if(diagnostics)diagnostics.push(file.name+": "+detail);
   if(!quiet)console.info("SPINDLE could not identify:",file.name,detail);
   return false;
  }
  const updates={
   title:data.title||track.title,
   artist:data.artist||track.artist,
   album:data.album||track.album||null,
   cover_url:data.cover_url||track.cover_url||null,
   musicbrainz_recording_id:data.recording_id||null,
   musicbrainz_release_id:data.release_id||null,
   identified_at:new Date().toISOString()
  };
  const {error:updateError}=await client.from("tracks").update(updates).eq("id",track.id);
  if(updateError)throw updateError;
  Object.assign(track,updates);
  render();
  return true;
 }catch(error){
  console.error("SPINDLE identification failed:",file.name,error);
  if(diagnostics)diagnostics.push(file.name+": "+(error?.message||String(error)));
  if(!quiet)alert("The track was uploaded, but SPINDLE couldn't identify it: "+(error?.message||String(error)));
  return false;
 }
}
async function identifyMissingTracks(){
 const pending=tracks.filter(t=>!t.cover_url||!t.musicbrainz_recording_id);
 if(!pending.length){alert("All tracks already have identification data.");return}
 const button=$("identifyMissing");
 button.disabled=true;
 let metadataMatched=0,artworkMatched=0,checked=0;
 const diagnostics=[];
 try{
  for(const track of pending){
   button.textContent="Identifying "+(checked+1)+"/"+pending.length+"…";
   const {data,error}=await client.storage.from("music").download(track.storage_path);
   if(error){console.error("SPINDLE could not download track:",error);diagnostics.push((track.title||"Track")+": download failed: "+error.message);checked++;continue}
   const file=new File([data],track.title||"audio-file",{type:track.file_type||data.type||"audio/mpeg"});
   let tagsFound=false;
   try{tagsFound=await applyEmbeddedTags(file,track)}catch(tagError){console.warn('SPINDLE: embedded tag update failed',tagError)}
   const acoustidMatched=await identifyTrack(file,track,true,diagnostics);
   let artworkFound=false;
   try{artworkFound=await applyArtwork(file,track,diagnostics)}catch(artError){console.warn('SPINDLE: artwork update failed',artError)}
   if(tagsFound||acoustidMatched)metadataMatched++;
   if(artworkFound)artworkMatched++;
   checked++;
  }
  const details=diagnostics.length?"\n\nDetails:\n"+diagnostics.slice(0,12).join("\n"):"";
  alert("Identification finished. Metadata matched "+metadataMatched+" of "+checked+" tracks. Album artwork found or verified for "+artworkMatched+" of "+checked+" tracks."+details);
 }catch(error){
  console.error("SPINDLE identification scan stopped:",error);
  alert("Identification stopped: "+(error?.message||String(error)));
 }finally{button.disabled=false;button.textContent="✦ Identify missing"}
}
function setAcoustidView(state,message){
 $("acoustidStatus").textContent=message;
 $("connectAcoustid").classList.toggle("hidden",state==="approved");
 $("disconnectAcoustid").classList.toggle("hidden",state!=="approved");
 $("checkAcoustid").classList.toggle("hidden",state!=="pending");
}
async function refreshAcoustidStatus(showErrors=true){
 if(!client)return;
 try{
  const result=await acoustidCall("status");
  if(result.state==="approved")setAcoustidView("approved","Connected. SPINDLE can use your AcoustID account for music recognition.");
  else if(result.state==="pending")setAcoustidView("pending","Waiting for approval. Keep this window open while you approve the request.");
  else setAcoustidView("disconnected","Not connected. Connect AcoustID to enable recognition from 1 January 2027.");
 }catch(error){if(showErrors)setAcoustidView("error",error.message)}
}
async function startAcoustidLink(){
 $("connectAcoustid").disabled=true;
 $("acoustidStatus").textContent="Requesting a secure connection…";
 try{
  const result=await acoustidCall("start");
  if(result.state==="approved"){setAcoustidView("approved","Your AcoustID account is already connected.");return}
  $("acoustidLink").href=result.url;
  $("acoustidLink").textContent="Open AcoustID approval page";
  $("acoustidCode").textContent=result.code||"";
  $("acoustidInstructions").classList.remove("hidden");
  setAcoustidView("pending","Approve the request on AcoustID, then return here. SPINDLE checks automatically.");
  if(acoustidTimer)clearInterval(acoustidTimer);
  acoustidTimer=setInterval(async()=>{
   try{
    const status=await acoustidCall("status");
    if(status.state==="approved"){clearInterval(acoustidTimer);acoustidTimer=null;setAcoustidView("approved","Connected. SPINDLE can use your AcoustID account for music recognition.");}
    else if(status.state!=="pending"){clearInterval(acoustidTimer);acoustidTimer=null;setAcoustidView("disconnected","The request was not approved or has expired. Start again when ready.");}
   }catch(error){console.error(error)}
  },5000);
 }catch(error){$("acoustidStatus").textContent=error.message}
 finally{$("connectAcoustid").disabled=false}
}
async function disconnectAcoustid(){
 if(!confirm("Disconnect your AcoustID account from SPINDLE?"))return;
 try{
  await acoustidCall("disconnect");
  if(acoustidTimer)clearInterval(acoustidTimer);
  acoustidTimer=null;
  $("acoustidInstructions").classList.add("hidden");
  $("acoustidCode").textContent="";
  setAcoustidView("disconnected","AcoustID disconnected.");
 }catch(error){$("acoustidStatus").textContent=error.message}
}
function authDialog(m){mode=m;$("authTitle").textContent=m==="signup"?"Create your account":"Log in";$("authSubmit").textContent=m==="signup"?"Create account":"Log in";$("authMessage").textContent="";$("authDialog").showModal()}
function userChanged(u){$("accountText").textContent=u?.email||"Not signed in";$("loginBtn").classList.toggle("hidden",!!u);$("signupBtn").classList.toggle("hidden",!!u);$("logoutBtn").classList.toggle("hidden",!u);$("acoustidBtn").classList.toggle("hidden",!u);$("newPlaylist").disabled=!u}

function renderRemotePlayback(){
 const node=$("remoteStatus");if(!node)return;
 const state=playbackChannel?.presenceState?.()||{};
 const entries=Object.values(state).flat().filter(p=>p?.device==="android"&&p?.title);
 const latest=entries.sort((a,b)=>String(b.updated_at||"").localeCompare(String(a.updated_at||"")))[0];
 node.textContent=latest?(latest.is_playing?"Playing on your Android phone: ":"Paused on your Android phone: ")+latest.title+(latest.artist?" · "+latest.artist:""):"Waiting for Android playback…";
 node.classList.remove("hidden");
}
async function connectPlaybackPresence(user){
 if(!client||!user?.id)return;
 if(playbackChannel&&playbackUserId===user.id){renderRemotePlayback();return}
 if(playbackChannel)await client.removeChannel(playbackChannel);
 playbackUserId=user.id;
 const node=$("remoteStatus");
 if(node){node.textContent="Connecting to device playback…";node.classList.remove("hidden")}
 playbackChannel=client.channel("spindle:user:"+user.id,{config:{private:true,presence:{key:"web-"+crypto.randomUUID()}}});
 playbackChannel.on("presence",{event:"sync"},renderRemotePlayback)
  .on("presence",{event:"join"},renderRemotePlayback)
  .on("presence",{event:"leave"},renderRemotePlayback)
  .subscribe((status,error)=>{
   if(status==="SUBSCRIBED"){renderRemotePlayback();console.info("SPINDLE playback presence connected")}
   else if(status==="CHANNEL_ERROR"||status==="TIMED_OUT"||status==="CLOSED"){
    const detail=error?.message||status;
    if(node){node.textContent="Device playback connection failed: "+detail;node.classList.remove("hidden")}
    console.error("SPINDLE playback presence subscription failed:",status,error);
   }
  });
}
async function disconnectPlaybackPresence(){
 if(playbackChannel&&client)await client.removeChannel(playbackChannel);
 playbackChannel=null;playbackUserId=null;
 const node=$("remoteStatus");if(node){node.textContent="";node.classList.add("hidden")}
}

async function refresh(){
 if(!client)return;
 const {data:{user},error:authError}=await client.auth.getUser();
 if(authError){console.error(authError);return}
 userChanged(user);
 if(!user){await disconnectPlaybackPresence();if(acoustidTimer)clearInterval(acoustidTimer);acoustidTimer=null;tracks=[];playlists=[];playlistTrackIds.clear();activePlaylistId=null;render();renderPlaylists();return}
 const [trackResult,playlistResult]=await Promise.all([
  client.from("tracks").select("*").order("created_at",{ascending:false}),
  client.from("playlists").select("*").order("created_at",{ascending:false})
 ]);
 if(trackResult.error||playlistResult.error){console.error(trackResult.error||playlistResult.error);alert((trackResult.error||playlistResult.error).message);return}
 await connectPlaybackPresence(user);tracks=trackResult.data||[];playlists=playlistResult.data||[];
 if(activePlaylistId&&!playlists.some(p=>p.id===activePlaylistId))activePlaylistId=null;
 await loadActivePlaylist();renderPlaylists();render();refreshAcoustidStatus(false);
}
async function loadActivePlaylist(){
 playlistTrackIds.clear();
 if(!client||!activePlaylistId)return;
 const {data,error}=await client.from("playlist_tracks").select("track_id").eq("playlist_id",activePlaylistId);
 if(error){console.error(error);alert(error.message);return}
 (data||[]).forEach(x=>playlistTrackIds.add(x.track_id));
}
function renderPlaylists(){
 const list=$("playlistList");
 list.innerHTML=playlists.length?playlists.map(p=>`<button class="playlist-link ${p.id===activePlaylistId?"active":""}" data-playlist="${escapeHtml(p.id)}">♫ <span>${escapeHtml(p.name)}</span></button>`).join(""):'<p class="playlist-empty">No playlists yet</p>';
 $("allTracks").classList.toggle("active",!activePlaylistId);
 const active=playlists.find(p=>p.id===activePlaylistId);
 $("libraryTitle").textContent=active?active.name:"Your library";
 $("deletePlaylist").classList.toggle("hidden",!active);
}
function render(){
 const q=$("search").value.toLowerCase();
 const base=activePlaylistId?tracks.filter(t=>playlistTrackIds.has(t.id)):tracks;
 const list=base.filter(t=>(t.title+" "+(t.artist||"")+" "+(t.album||"")).toLowerCase().includes(q));
 $("tracks").innerHTML=list.length?list.map(t=>{
  const i=tracks.indexOf(t),action=activePlaylistId?`<button data-remove="${escapeHtml(t.id)}" class="track-action">Remove</button>`:`<button data-add="${escapeHtml(t.id)}" class="track-action">＋ Playlist</button>`;
  return `<div class="track"><div class="track-cover">${t.cover_url?`<img src="${escapeHtml(t.cover_url)}" alt="">`:"♫"}</div><div class="track-info"><strong>${escapeHtml(t.title)}</strong><small>${escapeHtml(t.artist||"Unknown artist")}${t.album?" · "+escapeHtml(t.album):""}</small></div><span class="track-type">${escapeHtml(t.file_type||"Audio")}</span>${action}<button data-play="${i}" aria-label="Play ${escapeHtml(t.title)}">▶</button></div>`
 }).join(""):`<div class="empty"><div class="empty-icon">♫</div><h3>${activePlaylistId?"This playlist is empty":tracks.length?"No matches":"Your library starts here"}</h3><p>${activePlaylistId?"Add tracks from Your library using the ＋ Playlist button.":tracks.length?"Try another search.":"Upload audio files you own to see them here."}</p></div>`;
}
async function play(i){
 if(!client||!tracks[i])return;
 current=i;const t=tracks[i],{data,error}=await client.storage.from("music").createSignedUrl(t.storage_path,3600);
 if(error){alert(error.message);return}
 audio.src=data.signedUrl;await audio.play();$("nowTitle").textContent=t.title;$("nowArtist").textContent=t.artist||"Unknown artist";$("play").textContent="Ⅱ";
}
async function upload(fs){
 if(!client){alert("Add your Supabase settings in web/config.js first.");return}
 const {data:{user}}=await client.auth.getUser();
 if(!user){authDialog("login");return}
 for(const f of fs){
  if(!f.type.startsWith("audio/"))continue;
  const path=user.id+"/"+crypto.randomUUID()+"-"+f.name.replace(/[^a-zA-Z0-9._-]/g,"_");
  const {error}=await client.storage.from("music").upload(path,f,{contentType:f.type});
  if(error){alert(error.message);continue}
  const fallbackTitle=f.name.replace(/\.[^.]+$/,"");
  const tags=await readEmbeddedTags(f);
  const saved=await client.from('tracks').insert({
   user_id:user.id,
   title:tags.title||fallbackTitle,
   artist:tags.artist||'Unknown artist',
   album:tags.album||null,
   storage_path:path,
   file_type:f.type
  }).select().single();
  if(saved.error){alert(saved.error.message);continue}
  await identifyTrack(f,saved.data);
  try{await applyArtwork(f,saved.data)}catch(artError){console.warn('SPINDLE: artwork lookup failed',artError)}
 }
 await refresh();
}
async function createPlaylist(){
 if(!client)return;
 const {data:{user}}=await client.auth.getUser();
 if(!user){authDialog("login");return}
 const name=prompt("Name your playlist:");
 if(!name||!name.trim())return;
 const {data,error}=await client.from("playlists").insert({user_id:user.id,name:name.trim()}).select().single();
 if(error){alert(error.message);return}
 activePlaylistId=data.id;await refresh();
}
async function addToPlaylist(trackId){
 if(!playlists.length){alert("Create a playlist first.");return}
 const choices=playlists.map((p,i)=>`${i+1}. ${p.name}`).join("\n");
 const answer=prompt("Choose a playlist by number:\n"+choices);
 if(answer===null)return;
 const index=Number(answer)-1,p=playlists[index];
 if(!Number.isInteger(index)||!p){alert("That playlist number isn't valid.");return}
 const {error}=await client.from("playlist_tracks").insert({playlist_id:p.id,track_id:trackId,position:Date.now()%2147483647});
 if(error){alert(error.message);return}
 if(activePlaylistId===p.id)await loadActivePlaylist();
 render();
}
async function removeFromPlaylist(trackId){
 if(!activePlaylistId)return;
 const {error}=await client.from("playlist_tracks").delete().eq("playlist_id",activePlaylistId).eq("track_id",trackId);
 if(error){alert(error.message);return}
 await loadActivePlaylist();render();
}
async function deleteActivePlaylist(){
 const p=playlists.find(x=>x.id===activePlaylistId);if(!p)return;
 if(!confirm(`Delete playlist "${p.name}"? Your music files will not be deleted.`))return;
 const {error}=await client.from("playlists").delete().eq("id",p.id);
 if(error){alert(error.message);return}
 activePlaylistId=null;await refresh();
}
$("acoustidBtn").onclick=async()=>{$("acoustidDialog").showModal();$("acoustidInstructions").classList.add("hidden");$("acoustidCode").textContent="";await refreshAcoustidStatus()};
$("connectAcoustid").onclick=startAcoustidLink;
$("checkAcoustid").onclick=()=>refreshAcoustidStatus();
$("disconnectAcoustid").onclick=disconnectAcoustid;
$("loginBtn").onclick=()=>authDialog("login");
$("signupBtn").onclick=()=>authDialog("signup");
$("logoutBtn").onclick=async()=>{await client?.auth.signOut();await refresh()};
$("authForm").onsubmit=async e=>{
 e.preventDefault();if(!client){$("authMessage").textContent="Configure Supabase in web/config.js first.";return}
 const email=$("email").value,password=$("password").value;
 const r=mode==="signup"?await client.auth.signUp({email,password}):await client.auth.signInWithPassword({email,password});
 if(r.error){$("authMessage").textContent=r.error.message;return}
 if(mode==="signup"&&!r.data.session){$("authMessage").textContent="Check your email to confirm your account.";return}
 $("authDialog").close();await refresh();
};
$("uploadBtn").onclick=$("uploadHero").onclick=()=>$("fileInput").click();
$("identifyMissing").onclick=identifyMissingTracks;
$("fileInput").onchange=e=>{upload([...e.target.files]);e.target.value=""};
$("search").oninput=render;
$("newPlaylist").onclick=createPlaylist;
$("deletePlaylist").onclick=deleteActivePlaylist;
$("allTracks").onclick=async()=>{activePlaylistId=null;playlistTrackIds.clear();renderPlaylists();render()};
$("playlistList").onclick=async e=>{const b=e.target.closest("[data-playlist]");if(!b)return;activePlaylistId=b.dataset.playlist;await loadActivePlaylist();renderPlaylists();render()};
$("tracks").onclick=e=>{
 const playButton=e.target.closest("[data-play]"),addButton=e.target.closest("[data-add]"),removeButton=e.target.closest("[data-remove]");
 if(playButton)play(Number(playButton.dataset.play));
 if(addButton)addToPlaylist(addButton.dataset.add);
 if(removeButton)removeFromPlaylist(removeButton.dataset.remove);
};
$("play").onclick=()=>{if(!audio.src&&tracks.length)play(0);else if(audio.paused){audio.play();$("play").textContent="Ⅱ"}else{audio.pause();$("play").textContent="▶"}};
$("prev").onclick=()=>{if(tracks.length)play(Math.max(0,current-1))};
$("next").onclick=()=>{if(tracks.length)play(Math.min(tracks.length-1,current+1))};
audio.onended=()=>{if(current<tracks.length-1)play(current+1);else $("play").textContent="▶"};
audio.ontimeupdate=()=>{$("seek").value=audio.duration?audio.currentTime/audio.duration*1000:0;$("elapsed").textContent=fmt(audio.currentTime);$("duration").textContent=fmt(audio.duration)};
$("seek").oninput=e=>{if(audio.duration)audio.currentTime=+e.target.value/1000*audio.duration};
$("volume").oninput=e=>audio.volume=+e.target.value;
if(client){client.auth.onAuthStateChange(()=>setTimeout(refresh,0));refresh()}
else{userChanged(null);$("tracks").innerHTML='<div class="empty"><h3>Connect your library</h3><p>Add your Supabase project URL and public key in web/config.js.</p></div>'}
})();