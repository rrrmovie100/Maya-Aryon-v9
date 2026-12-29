const $ = (id) => document.getElementById(id);
const bridge = window.MayaBridge;
const state = { memory: bridge ? JSON.parse(bridge.getMemory()) : { learned: {} } };

state.memory.learned = JSON.parse(localStorage.getItem("learned") || "{}");

function log(msg) {
  window.MayaBridge?.progress(String(msg));
  $("logView").textContent = `${new Date().toLocaleTimeString()} — ${msg}\n` + $("logView").textContent;
}

window.onNativeTranscript = (text) => { $("cmdInput").value = text; runLoop(text); };
window.onHudStateChanged = (s) => { $("hudState").textContent = s; };

async function askBrain(transcript) {
  const provider = $("providerSelect").value;
  const model = $("modelInput").value.trim();
  const apiKey = $("apiKeyInput").value.trim();

  if (!apiKey) {
    const app = transcript.match(/^(?:open\s+(.+)|(.+?)\s+(?:ওপেন\s*কর\S*|খোল\S*))$/i);
    const name = app && (app[1] || app[2]).replace(/ইউটিউব/, "YouTube").replace(/ইনস্টাগ্রাম/, "Instagram").replace(/হোয়াটসঅ্যাপ/, "WhatsApp");
    const nav = /হোম|home/i.test(transcript) ? "home" : /পেছনে|পিছনে|back/i.test(transcript) ? "back" : /স্ক্রল|scroll/i.test(transcript) ? "scroll" : null;
    const call = transcript.match(/^(.+?)\s*(?:কে)\s+(?:ফোন|কল)\s*(?:দাও|দে|করো)/);
    if (call) return { reply: "নিশ্চিত করুন।", steps: [{ action: "call", text: call[1] }] };
    if (/(ফোন|কল)\s*(ধরো|রিসিভ)/.test(transcript)) return { reply: "ধরছি।", steps: [{ action: "answer" }] };
    return {
      reply: name || nav ? "ঠিক আছে, করছি।" : "এই কাজের জন্য API Key দিন।",
      steps: name ? [{ action: "open_app", text: name }] : nav ? [{ action: nav }] : []
    };
  }

  const prompt = 'You are Maya Orion-X, created by md shovo Prodhan. Speak warm, sweet Bangla. For open_app put the app name in text. Be honest about what you cannot do. Return ONLY JSON: {"reply":"short Bangla status","steps":[{"action":"open_app|click_text|type|scroll|back|home|call|answer","package":"","text":""}]}';
  const user = `Memory: ${JSON.stringify(state.memory)}\nCommand: ${transcript}`;
  if (provider === "claude") {
    const r = await fetch("https://api.anthropic.com/v1/messages", {
      method: "POST",
      headers: { "content-type": "application/json", "x-api-key": apiKey, "anthropic-version": "2023-06-01", "anthropic-dangerous-direct-browser-access": "true" },
      body: JSON.stringify({ model, max_tokens: 1000, system: prompt, messages: [{ role: "user", content: user }] })
    });
    const d = await r.json();
    if (!r.ok) throw new Error(d?.error?.message || r.status);
    return JSON.parse(d.content.find((c) => c.type === "text").text.replace(/```json|```/g, "").trim());
  }
  const gemini = provider === "gemini";
  const url = gemini
    ? `https://generativelanguage.googleapis.com/v1beta/models/${encodeURIComponent(model)}:generateContent`
    : `https://api.${provider === "openai" ? "openai.com" : "groq.com/openai"}/v1/chat/completions`;
  const headers = { "Content-Type": "application/json" };
  if (gemini) headers["x-goog-api-key"] = apiKey;
  else headers.Authorization = `Bearer ${apiKey}`;
  const body = gemini
    ? { contents: [{ parts: [{ text: `${prompt}\n${user}` }] }] }
    : { model, response_format: { type: "json_object" },
        messages: [{ role: "system", content: prompt }, { role: "user", content: user }] };

  const res = await fetch(url, { method: "POST", headers, body: JSON.stringify(body) });
  const data = await res.json();
  if (!res.ok) throw new Error(data?.error?.message || res.status);
  const raw = gemini ? data.candidates[0].content.parts[0].text : data.choices[0].message.content;
  return JSON.parse(raw.replace(/```json|```/g, "").trim());
}

async function runLoop(transcript) {
  if (!transcript.trim()) return;
  const note = transcript.match(/^মনে\s*রাখ\S*\s+(.+)/);
  if (note) {
    state.memory.learned[Date.now()] = note[1];
    localStorage.setItem("learned", JSON.stringify(state.memory.learned));
    bridge?.speak("মনে রাখলাম।");
    return;
  }
  if (bridge && !bridge.canChat()) return log("আজকের ফ্রি ১০ মিনিট শেষ।");
  bridge?.setHudState("thinking");
  try {
    const plan = await askBrain(transcript);
    if (plan.reply) { log(plan.reply); bridge?.speak(plan.reply); }
    for (const step of plan.steps || []) {
      // Native code decides which steps need confirmation.
      if (!bridge?.executeStep(JSON.stringify(step))) { log(`অনুমতি বা সেটআপ প্রয়োজন: ${step.action}`); break; }
      log(`চলছে: ${step.action} ${step.text || ""}`);
      await new Promise((done) => setTimeout(done, 1500));
    }
  } catch (err) {
    log(`ত্রুটি: ${err.message}`);
    bridge?.speak("API বা নেটওয়ার্কে সমস্যা হয়েছে।");
  } finally {
    bridge?.setHudState("idle");
  }
}

$("providerSelect").onchange = (e) => {
  $("modelInput").value = { groq: "openai/gpt-oss-120b", gemini: "gemini-flash-latest", claude: "claude-sonnet-5-6", openai: "" }[e.target.value];
};
$("listenBtn").onclick = () => bridge?.startListening();
$("overlayBtn").onclick = () => bridge?.toggleOverlay();
$("accBtn").onclick = () => bridge?.openAccessibilitySettings();
$("sendBtn").onclick = () => runLoop($("cmdInput").value);

// Settings are kept on this phone.
for (const id of ["providerSelect", "modelInput", "apiKeyInput", "pitch", "rate", "readNotif", "ytKey", "channel", "fbPage"]) {
  const el = $(id), key = "set_" + id, prop = el.type === "checkbox" ? "checked" : "value";
  const saved = localStorage.getItem(key);
  if (saved !== null) el[prop] = prop === "checked" ? saved === "true" : saved;
  el.addEventListener("change", () => { localStorage.setItem(key, el[prop]); applyVoice(); });
}
function applyVoice() { bridge?.configure(Number($("pitch").value), Number($("rate").value), $("readNotif").checked); }
applyVoice();

let lastContent = "";
async function content(task) {
  if (!$("apiKeyInput").value.trim()) return log("আগে API Key দিন।");
  log("তৈরি হচ্ছে…");
  try {
    const plan = await askBrain(`${task} Put the full Bangla answer as one string in "reply", with no steps. Data: ${$("topic").value}`);
    lastContent = plan.reply;
    log(lastContent);
  } catch (err) { log(`ত্রুটি: ${err.message}`); }
}
$("seoBtn").onclick = () => content("Write a YouTube title, description and tags.");
$("statBtn").onclick = () => content("Analyze these channel statistics and suggest improvements. Do not invent numbers.");
$("notifBtn").onclick = () => bridge?.openNotificationAccess();
$("shareBtn").onclick = () => bridge?.shareVideo($("target").value, $("desc").value || lastContent);
$("missionBtn").onclick = () => {
  const [h, m] = $("missionTime").value.split(":").map(Number);
  if (Number.isNaN(m)) return log("সময় দিন।");
  bridge?.schedule(h, m, $("missionText").value);
  log("প্রতিদিনের রিমাইন্ডার সেট হলো।");
};

window.onStatus = log;
$("pickBtn").onclick = () => bridge?.pickVideo();
const edit = (mute) => bridge?.trim(Number($("from").value), Number($("to").value), mute);
$("trimBtn").onclick = () => edit(false);
$("muteBtn").onclick = () => edit(true);
$("ytBtn").onclick = () => bridge?.upload("youtube", $("ytToken").value.trim(), "", $("title").value, $("desc").value);
$("fbBtn").onclick = () => bridge?.upload("facebook", $("fbToken").value.trim(), $("fbPage").value.trim(), $("title").value, $("desc").value);
$("channelBtn").onclick = async () => {
  try {
    const q = new URLSearchParams({ part: "snippet,statistics", id: $("channel").value.trim(), key: $("ytKey").value.trim() });
    const d = await (await fetch(`https://www.googleapis.com/youtube/v3/channels?${q}`)).json();
    if (!d.items?.length) throw new Error(d.error?.message || "চ্যানেল পাওয়া যায়নি");
    const s = d.items[0].statistics;
    $("topic").value = `${d.items[0].snippet.title}: subscribers ${s.subscriberCount}, views ${s.viewCount}, videos ${s.videoCount}`;
    log($("topic").value);
  } catch (err) { log(`ত্রুটি: ${err.message}`); }
};
$("visionBtn").onclick = () => bridge?.pickImage();
window.onImage = async (data) => {
  try {
    if ($("providerSelect").value !== "gemini") return log("ভিশনের জন্য Gemini বেছে নিন।");
    const res = await fetch(`https://generativelanguage.googleapis.com/v1beta/models/${encodeURIComponent($("modelInput").value)}:generateContent`, {
      method: "POST",
      headers: { "Content-Type": "application/json", "x-goog-api-key": $("apiKeyInput").value.trim() },
      body: JSON.stringify({ contents: [{ parts: [{ text: "ছবিতে কী আছে বাংলায় বলো।" }, { inline_data: { mime_type: "image/jpeg", data } }] }] })
    });
    const d = await res.json();
    if (!res.ok) throw new Error(d.error?.message);
    const answer = d.candidates[0].content.parts[0].text;
    log(answer);
    bridge?.speak(answer);
  } catch (err) { log(`ত্রুটি: ${err.message}`); }
};

const showLock = () => { $("lockBox").style.display = bridge?.isUnlocked() ? "none" : ""; };
$("unlockBtn").onclick = () => { if (!bridge?.unlock($("password").value)) log("পাসওয়ার্ড ভুল।"); showLock(); };
$("permBtn").onclick = () => bridge?.askPermissions();
showLock();

const render = (from, to, mute, reel) =>
  bridge?.edit(from, to, mute, reel, $("gray").checked, $("overlayText").value);
$("trimBtn").onclick = () => render(Number($("from").value), Number($("to").value), false, $("reel").checked);
$("muteBtn").onclick = () => render(Number($("from").value), Number($("to").value), true, $("reel").checked);
$("autoBtn").onclick = () => render(0, 30, false, true);
$("musicBtn").onclick = () => bridge?.pickMusic();
$("planBtn").onclick = () => {
  const at = new Date($("when").value).getTime();
  if (!(at > Date.now())) return log("ভবিষ্যতের সময় দিন।");
  bridge?.plan(at, $("ytClient").value.trim(), $("ytSecret").value.trim(), $("ytRefresh").value.trim(),
    $("title").value, $("desc").value, $("privacy").value);
};

setInterval(() => { $("clock").textContent = new Date().toLocaleString("bn-BD"); }, 1000);
