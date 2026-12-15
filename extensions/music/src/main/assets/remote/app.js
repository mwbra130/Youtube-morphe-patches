(() => {
  "use strict";

  const $ = (id) => document.getElementById(id);
  const state = { token: sessionStorage.getItem("morpheRemoteToken") || "", snapshot: null, pollTimer: 0, busy: false, seekTimer: 0, toastTimer: 0 };
  const pairPanel = $("pairPanel");
  const remotePanel = $("remotePanel");

  function showToast(message) {
    $("toast").textContent = message;
    $("toast").classList.add("show");
    clearTimeout(state.toastTimer);
    state.toastTimer = setTimeout(() => $("toast").classList.remove("show"), 2400);
  }

  function setConnection(connected, text) {
    $("connectionDot").parentElement.classList.toggle("online", connected);
    $("connectionText").textContent = text;
  }

  function showPair(message) {
    state.token = "";
    sessionStorage.removeItem("morpheRemoteToken");
    pairPanel.hidden = false;
    remotePanel.hidden = true;
    $("pairError").textContent = message || "";
    setConnection(false, "Not connected");
  }

  async function request(path, options) {
    const config = Object.assign({ cache: "no-store" }, options || {});
    config.headers = Object.assign({}, config.headers || {});
    if (state.token) config.headers.Authorization = "Bearer " + state.token;
    const response = await fetch(path, config);
    let data;
    try { data = await response.json(); } catch (_) { data = { ok: false, error: "Invalid phone response" }; }
    if (!response.ok) {
      const error = new Error(data.error || ("Request failed (" + response.status + ")"));
      error.status = response.status;
      throw error;
    }
    return data;
  }

  function uuid() {
    return "xxxxxxxx-xxxx-4xxx-yxxx-xxxxxxxxxxxx".replace(/[xy]/g, (c) => {
      const r = Math.random() * 16 | 0;
      return (c === "x" ? r : (r & 3 | 8)).toString(16);
    });
  }

  async function command(payload) {
    if (!state.token || state.busy) return;
    state.busy = true;
    try {
      const result = await request("/api/command", {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify(Object.assign({ id: uuid() }, payload))
      });
      if (result.ok === false) throw new Error(result.error || "Command failed");
      if (result.items) {
        result.clock = result.clock || {};
        result.clock.receivedAt = performance.now();
        render(result);
      } else await refresh();
    } catch (error) {
      if (error.status === 401) showPair(error.message);
      else showToast(error.message);
    } finally {
      state.busy = false;
    }
  }

  function formatTime(milliseconds) {
    const seconds = Math.max(0, Math.floor((Number(milliseconds) || 0) / 1000));
    return Math.floor(seconds / 60) + ":" + String(seconds % 60).padStart(2, "0");
  }

  function currentPosition(clock) {
    if (!clock) return 0;
    const elapsed = performance.now() - clock.receivedAt;
    const position = Number(clock.position) + (clock.playing ? elapsed * (Number(clock.speed) || 1) : 0);
    return Math.max(0, Math.min(Number(clock.duration) || 0, position));
  }

  function render(snapshot) {
    state.snapshot = snapshot;
    const clock = snapshot.clock || {};
    const rows = Array.isArray(snapshot.items) ? snapshot.items : [];
    const current = rows.find((item) => item.current) || null;
    const playing = !!clock.playing;
    $("trackTitle").textContent = current ? current.title || current.videoId : "Nothing playing";
    $("trackArtist").textContent = current ? current.artist || " " : "Open YouTube Music on your phone to load its queue.";
    $("playbackStatus").textContent = playing ? "Playing on phone" : "Paused on phone";
    $("playPause").textContent = playing ? "Ⅱ" : "▶";
    $("queueCount").textContent = String(rows.length);
    $("elapsed").textContent = formatTime(currentPosition(clock));
    $("duration").textContent = formatTime(clock.duration);
    $("seek").max = String(Math.max(1, Number(clock.duration) || 1));
    $("seek").value = String(currentPosition(clock));
    $("seek").disabled = !clock.videoId || !clock.duration;

    const cover = $("cover");
    cover.replaceChildren();
    if (current && current.artwork) {
      const image = document.createElement("img");
      image.alt = "Album artwork";
      image.src = "data:image/jpeg;base64," + current.artwork;
      cover.appendChild(image);
    } else {
      const glyph = document.createElement("span");
      glyph.textContent = "♪";
      cover.appendChild(glyph);
    }

    const queue = $("queue");
    queue.replaceChildren();
    rows.forEach((item, index) => {
      const row = document.createElement("div");
      row.className = "queue-item" + (item.current ? " current" : "");
      const thumb = document.createElement("img");
      thumb.className = "queue-thumb";
      thumb.alt = "";
      thumb.src = item.artwork ? "data:image/jpeg;base64," + item.artwork :
        (item.thumbnail || "");
      const meta = document.createElement("div");
      meta.className = "queue-meta";
      const title = document.createElement("div");
      title.className = "queue-title";
      title.textContent = item.title || item.videoId || "Unknown track";
      const artist = document.createElement("div");
      artist.className = "queue-artist";
      artist.textContent = item.artist || (item.current ? "Now playing" : "Queued");
      meta.append(title, artist);
      const actions = document.createElement("div");
      actions.className = "queue-actions";
      const play = document.createElement("button");
      play.type = "button";
      play.textContent = "▶";
      play.title = "Play this track";
      play.addEventListener("click", () => command({
        op: "PLAY", videoId: item.videoId, item: item.id
      }));
      actions.appendChild(play);
      if (!item.current) {
        const up = document.createElement("button");
        up.type = "button";
        up.textContent = "↑";
        up.title = "Move up";
        up.disabled = index === 0;
        up.addEventListener("click", () => moveItem(item.id, rows[Math.max(0, index - 1)].id));
        actions.appendChild(up);
      }
      const remove = document.createElement("button");
      remove.type = "button";
      remove.textContent = "×";
      remove.title = "Remove from queue";
      remove.addEventListener("click", () => command({
        op: "REMOVE", revision: snapshot.revision, lane: 0, item: item.id
      }));
      actions.appendChild(remove);
      row.append(thumb, meta, actions);
      queue.appendChild(row);
    });
    $("queueMessage").textContent = rows.length
      ? "Changes are applied to the queue on your phone."
      : "No queue items are available. Start a track on your phone first.";
    setConnection(true, "Connected to phone");
    pairPanel.hidden = true;
    remotePanel.hidden = false;
  }

  async function moveItem(item, target) {
    if (!state.snapshot) return;
    await command({
      op: "MOVE", revision: state.snapshot.revision, lane: 0, item, target
    });
  }

  async function refresh() {
    if (!state.token || state.busy) return;
    try {
      const snapshot = await request("/api/state");
      if (snapshot.ok === false) throw new Error(snapshot.error || "Phone player is unavailable");
      snapshot.clock = snapshot.clock || {};
      snapshot.clock.receivedAt = performance.now();
      render(snapshot);
    } catch (error) {
      if (error.status === 401) showPair(error.message);
      else {
        setConnection(false, "Phone unavailable");
        $("queueMessage").textContent = error.message;
      }
    }
  }

  function scheduleRefresh() {
    clearTimeout(state.pollTimer);
    if (!state.token) return;
    const delay = document.hidden ? 12000 : 3000;
    state.pollTimer = setTimeout(async () => {
      await refresh();
      scheduleRefresh();
    }, delay);
  }

  $("pairForm").addEventListener("submit", async (event) => {
    event.preventDefault();
    $("pairError").textContent = "";
    const code = $("pairCode").value.trim();
    if (!/^[0-9]{6}$/.test(code)) {
      $("pairError").textContent = "Enter the six-digit code shown on your phone.";
      return;
    }
    try {
      const response = await request("/api/pair", {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({ code })
      });
      state.token = response.token;
      sessionStorage.setItem("morpheRemoteToken", state.token);
      await refresh();
      scheduleRefresh();
    } catch (error) {
      $("pairError").textContent = error.message;
    }
  });

  $("playPause").addEventListener("click", () => {
    const clock = state.snapshot && state.snapshot.clock;
    const item = state.snapshot && state.snapshot.items.find((entry) => entry.current);
    if (!clock || !item) return showToast("No current track is available");
    command({
      op: "PLAY", videoId: item.videoId, item: item.id, playing: !clock.playing
    });
  });
  $("previous").addEventListener("click", () => command({ op: "SKIP_PREVIOUS" }));
  $("next").addEventListener("click", () => command({ op: "SKIP_NEXT" }));
  $("refresh").addEventListener("click", refresh);
  $("seek").addEventListener("change", () => {
    const clock = state.snapshot && state.snapshot.clock;
    if (clock && clock.videoId) command({
      op: "SEEK", videoId: clock.videoId, position: Number($("seek").value)
    });
  });
  $("addForm").addEventListener("submit", (event) => {
    event.preventDefault();
    const value = $("videoInput").value.trim();
    const match = value.match(/^[A-Za-z0-9_-]{11}$/) ||
      value.match(/(?:youtu\.be\/|[?&]v=|\/shorts\/|\/embed\/)([A-Za-z0-9_-]{11})/);
    const videoId = match ? (match[1] || match[0]) : "";
    if (!videoId) return showToast("Paste a valid YouTube video URL or 11-character video ID");
    command({ op: "ADD", videoId });
    $("videoInput").value = "";
  });
  $("disconnect").addEventListener("click", async () => {
    try { await request("/api/unpair", { method: "POST" }); } catch (_) {}
    showPair("This browser has been unpaired.");
    scheduleRefresh();
  });
  document.addEventListener("visibilitychange", scheduleRefresh);

  if (state.token) {
    pairPanel.hidden = true;
    remotePanel.hidden = false;
    refresh().then(scheduleRefresh);
  } else {
    showPair("");
  }
})();
