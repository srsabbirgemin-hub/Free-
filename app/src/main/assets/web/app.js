(() => {
  const WATCH_HISTORY_KEY = "streambox_watch_history_v1";
  const GUEST_TOKEN_KEY = "streambox_guest_token_v1";

  function loadStoredGuestToken() {
    try {
      return sessionStorage.getItem(GUEST_TOKEN_KEY);
    } catch {
      return null;
    }
  }

  function storeGuestToken(token) {
    try {
      if (token) sessionStorage.setItem(GUEST_TOKEN_KEY, token);
      else sessionStorage.removeItem(GUEST_TOKEN_KEY);
    } catch {}
  }

  const state = {
    activePortal: "videos", // "videos" | "files"
    allVideos: [],
    allFiles: [],
    categories: ["All"],
    fileCategories: ["All", "Photos", "Apps", "Documents", "Audio"],
    selectedCategory: "All",
    selectedFileCategory: "All",
    searchQuery: "",
    sortBy: "recent",
    currentVideo: null,
    autoPlayNext: true,
    allowGuestDownload: true,
    guestPinEnabled: false,
    guestToken: loadStoredGuestToken(),
    countedViews: new Set(),
  };

  const els = {
    brandHome: document.getElementById("brandHome"),
    searchInput: document.getElementById("searchInput"),
    clearSearchBtn: document.getElementById("clearSearchBtn"),
    modeVideosBtn: document.getElementById("modeVideosBtn"),
    modeFilesBtn: document.getElementById("modeFilesBtn"),
    categoryBar: document.getElementById("categoryBar"),
    librarySummary: document.getElementById("librarySummary"),

    videosPortalView: document.getElementById("videosPortalView"),
    filesPortalView: document.getElementById("filesPortalView"),

    continueSection: document.getElementById("continueSection"),
    continueRow: document.getElementById("continueRow"),
    recentSection: document.getElementById("recentSection"),
    popularSection: document.getElementById("popularSection"),
    recentRow: document.getElementById("recentRow"),
    popularRow: document.getElementById("popularRow"),
    videoGrid: document.getElementById("videoGrid"),
    emptyState: document.getElementById("emptyState"),
    sortRecentBtn: document.getElementById("sortRecentBtn"),
    sortPopularBtn: document.getElementById("sortPopularBtn"),
    allVideosHeading: document.getElementById("allVideosHeading"),

    filesGrid: document.getElementById("filesGrid"),
    filesEmptyState: document.getElementById("filesEmptyState"),
    allFilesHeading: document.getElementById("allFilesHeading"),

    playerSection: document.getElementById("playerSection"),
    videoPlayer: document.getElementById("videoPlayer"),
    skipBackBtn: document.getElementById("skipBackBtn"),
    skipFwdBtn: document.getElementById("skipFwdBtn"),
    pipBtn: document.getElementById("pipBtn"),
    autoPlayBtn: document.getElementById("autoPlayBtn"),
    downloadCurrentBtn: document.getElementById("downloadCurrentBtn"),
    closePlayerBtn: document.getElementById("closePlayerBtn"),
    playerTitle: document.getElementById("playerTitle"),
    playerCategory: document.getElementById("playerCategory"),
    playerSubBadge: document.getElementById("playerSubBadge"),
    playerViews: document.getElementById("playerViews"),
    playerSize: document.getElementById("playerSize"),
    playerDate: document.getElementById("playerDate"),
    playerDesc: document.getElementById("playerDesc"),
    upNextList: document.getElementById("upNextList"),

    photoModal: document.getElementById("photoModal"),
    photoModalTitle: document.getElementById("photoModalTitle"),
    closePhotoModal: document.getElementById("closePhotoModal"),
    photoPreviewImg: document.getElementById("photoPreviewImg"),
    photoModalMeta: document.getElementById("photoModalMeta"),
    photoDownloadBtn: document.getElementById("photoDownloadBtn"),

    pinModal: document.getElementById("pinModal"),
    pinForm: document.getElementById("pinForm"),
    roomPinInput: document.getElementById("roomPinInput"),
    pinError: document.getElementById("pinError"),

    requestBtn: document.getElementById("requestBtn"),
    requestModal: document.getElementById("requestModal"),
    closeRequestModal: document.getElementById("closeRequestModal"),
    requestForm: document.getElementById("requestForm"),
    reqNameInput: document.getElementById("reqNameInput"),
    reqMsgInput: document.getElementById("reqMsgInput"),
    reqStatus: document.getElementById("reqStatus"),
  };

  function getWatchHistory() {
    try {
      return JSON.parse(localStorage.getItem(WATCH_HISTORY_KEY) || "{}");
    } catch {
      return {};
    }
  }

  function saveWatchProgress(videoId, positionSec, durationSec) {
    if (!videoId || !durationSec || durationSec <= 0) return;
    try {
      const history = getWatchHistory();
      history[videoId] = { pos: positionSec, dur: durationSec, updatedAt: Date.now() };
      localStorage.setItem(WATCH_HISTORY_KEY, JSON.stringify(history));
    } catch {}
  }

  function authHeaders(extra = {}) {
    const h = { ...extra };
    if (state.guestToken) h["X-Guest-Token"] = state.guestToken;
    return h;
  }

  function withGuestToken(url) {
    if (!state.guestToken) return url;
    const sep = url.includes("?") ? "&" : "?";
    return `${url}${sep}gt=${encodeURIComponent(state.guestToken)}`;
  }

  function formatBytes(bytes) {
    if (!bytes || bytes <= 0) return "0 B";
    const units = ["B", "KB", "MB", "GB"];
    let i = 0;
    let val = bytes;
    while (val >= 1024 && i < units.length - 1) {
      val /= 1024;
      i++;
    }
    return `${val.toFixed(i === 0 ? 0 : 1)} ${units[i]}`;
  }

  function formatDuration(ms) {
    if (!ms || ms <= 0) return "0:00";
    const totalSec = Math.floor(ms / 1000);
    const h = Math.floor(totalSec / 3600);
    const m = Math.floor((totalSec % 3600) / 60);
    const s = totalSec % 60;
    if (h > 0) return `${h}:${String(m).padStart(2, "0")}:${String(s).padStart(2, "0")}`;
    return `${m}:${String(s).padStart(2, "0")}`;
  }

  function formatDate(ts) {
    if (!ts) return "";
    return new Date(ts).toLocaleDateString(undefined, {
      year: "numeric",
      month: "short",
      day: "numeric",
    });
  }

  function fallbackThumbSvg() {
    return (
      "data:image/svg+xml;utf8," +
      encodeURIComponent(
        `<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 320 180"><rect width="320" height="180" fill="#0D1B2A"/><polygon points="135,60 200,90 135,120" fill="#00E5FF"/></svg>`
      )
    );
  }

  async function init() {
    if (document.pictureInPictureEnabled && els.pipBtn) {
      els.pipBtn.classList.remove("hidden");
    }
    try {
      const infoRes = await fetch("/api/info");
      const info = await infoRes.json();
      state.allowGuestDownload = Boolean(info.allowGuestDownload);
      state.guestPinEnabled = Boolean(info.guestPinEnabled);
      if (state.guestPinEnabled && !state.guestToken) {
        els.pinModal.classList.remove("hidden");
        els.librarySummary.textContent = "Enter Room PIN to unlock portal";
        return;
      }
      await fetchLibrary();
    } catch {
      els.librarySummary.textContent = "Unable to reach local server";
    }
  }

  async function fetchLibrary() {
    try {
      const [videosRes, catsRes, filesRes] = await Promise.all([
        fetch("/api/videos", { headers: authHeaders() }),
        fetch("/api/categories", { headers: authHeaders() }),
        fetch("/api/files", { headers: authHeaders() }),
      ]);
      if (videosRes.status === 401 || filesRes.status === 401) {
        state.guestToken = null;
        storeGuestToken(null);
        els.pinModal.classList.remove("hidden");
        return;
      }
      state.allVideos = await videosRes.json();
      state.categories = ["All", ...(await catsRes.json())];
      state.allFiles = await filesRes.json();
      renderCategories();
      renderAll();
    } catch {
      els.librarySummary.textContent = "Unable to reach local server";
    }
  }

  function renderCategories() {
    els.categoryBar.innerHTML = "";
    const list = state.activePortal === "videos" ? state.categories : state.fileCategories;
    const activeVal = state.activePortal === "videos" ? state.selectedCategory : state.selectedFileCategory;
    list.forEach((cat) => {
      const btn = document.createElement("button");
      btn.type = "button";
      btn.className = "chip-btn" + (activeVal === cat ? " active" : "");
      btn.textContent = cat;
      btn.addEventListener("click", () => {
        if (state.activePortal === "videos") state.selectedCategory = cat;
        else state.selectedFileCategory = cat;
        renderCategories();
        renderAll();
      });
      els.categoryBar.appendChild(btn);
    });
  }

  function createVideoCard(video) {
    const history = getWatchHistory();
    const prog = history[video.id];
    const ratio = prog && prog.dur > 0 ? Math.min(100, Math.max(0, (prog.pos / prog.dur) * 100)) : 0;

    const card = document.createElement("article");
    card.className = "video-card";
    card.tabIndex = 0;

    const thumbWrap = document.createElement("div");
    thumbWrap.className = "thumb-wrap";
    const img = document.createElement("img");
    img.loading = "lazy";
    img.alt = video.title;
    img.src = video.hasThumbnail
      ? withGuestToken(`/api/thumb/${encodeURIComponent(video.id)}`)
      : fallbackThumbSvg();
    img.onerror = () => {
      img.src = fallbackThumbSvg();
    };
    const dur = document.createElement("span");
    dur.className = "duration-badge";
    dur.textContent = formatDuration(video.durationMs);
    thumbWrap.appendChild(img);
    thumbWrap.appendChild(dur);

    if (video.hasSubtitle) {
      const cc = document.createElement("span");
      cc.className = "cc-badge";
      cc.textContent = "CC";
      thumbWrap.appendChild(cc);
    }

    if (ratio > 2) {
      const bar = document.createElement("div");
      bar.className = "watch-progress-bar";
      const fill = document.createElement("div");
      fill.className = "watch-progress-fill";
      fill.style.width = `${ratio.toFixed(0)}%`;
      bar.appendChild(fill);
      thumbWrap.appendChild(bar);
    }

    const body = document.createElement("div");
    body.className = "card-body";
    const title = document.createElement("div");
    title.className = "card-title";
    title.textContent = video.title;

    const meta = document.createElement("div");
    meta.className = "card-meta";
    const cat = document.createElement("span");
    cat.className = "badge";
    cat.textContent = video.category;
    const views = document.createElement("span");
    views.textContent = `${video.viewCount} views`;
    const size = document.createElement("span");
    size.textContent = formatBytes(video.sizeBytes);
    meta.append(cat, views, size);

    body.append(title, meta);

    if (state.allowGuestDownload) {
      const footer = document.createElement("div");
      footer.className = "card-footer-row";
      const dl = document.createElement("a");
      dl.className = "btn-mini";
      dl.href = withGuestToken(`/api/download/${encodeURIComponent(video.id)}`);
      dl.setAttribute("download", "");
      dl.textContent = "Download";
      dl.addEventListener("click", (e) => e.stopPropagation());
      footer.appendChild(dl);
      body.appendChild(footer);
    }

    card.append(thumbWrap, body);
    card.addEventListener("click", () => openPlayer(video));
    card.addEventListener("keydown", (e) => {
      if (e.key === "Enter" || e.key === " ") {
        e.preventDefault();
        openPlayer(video);
      }
    });
    return card;
  }

  function createSharedFileCard(file) {
    const card = document.createElement("article");
    card.className = "file-card";

    const previewBox = document.createElement("div");
    previewBox.className = "file-preview-box";
    if (file.isImage) {
      const img = document.createElement("img");
      img.loading = "lazy";
      img.alt = file.title;
      img.src = withGuestToken(`/api/files/${encodeURIComponent(file.id)}/preview`);
      img.onerror = () => {
        img.src = fallbackThumbSvg();
      };
      previewBox.appendChild(img);
      previewBox.addEventListener("click", () => openPhotoLightbox(file));
    } else {
      const ext = (file.originalFileName.split(".").pop() || "FILE").toUpperCase().slice(0, 6);
      const pill = document.createElement("span");
      pill.className = "file-ext-pill";
      pill.textContent = ext;
      previewBox.appendChild(pill);
    }

    const body = document.createElement("div");
    body.className = "card-body";
    const title = document.createElement("div");
    title.className = "card-title";
    title.textContent = file.title;

    const meta = document.createElement("div");
    meta.className = "card-meta";
    const cat = document.createElement("span");
    cat.className = "badge";
    cat.textContent = file.category;
    const size = document.createElement("span");
    size.textContent = formatBytes(file.sizeBytes);
    const dt = document.createElement("span");
    dt.textContent = formatDate(file.createdAt);
    meta.append(cat, size, dt);

    body.append(title, meta);

    const footer = document.createElement("div");
    footer.className = "card-footer-row";
    const nameHint = document.createElement("span");
    nameHint.className = "muted-label";
    nameHint.style.fontSize = "0.75rem";
    nameHint.textContent = file.originalFileName;
    footer.appendChild(nameHint);

    if (state.allowGuestDownload) {
      const dl = document.createElement("a");
      dl.className = "btn-mini";
      dl.href = withGuestToken(`/api/files/${encodeURIComponent(file.id)}/download`);
      dl.setAttribute("download", file.originalFileName);
      dl.textContent = "Download";
      footer.appendChild(dl);
    }
    body.appendChild(footer);

    card.append(previewBox, body);
    return card;
  }

  function openPhotoLightbox(file) {
    els.photoModalTitle.textContent = file.title;
    els.photoPreviewImg.src = withGuestToken(`/api/files/${encodeURIComponent(file.id)}/preview`);
    els.photoModalMeta.textContent = `${file.originalFileName} · ${formatBytes(file.sizeBytes)}`;
    if (state.allowGuestDownload) {
      els.photoDownloadBtn.href = withGuestToken(`/api/files/${encodeURIComponent(file.id)}/download`);
      els.photoDownloadBtn.setAttribute("download", file.originalFileName);
      els.photoDownloadBtn.classList.remove("hidden");
    } else {
      els.photoDownloadBtn.classList.add("hidden");
    }
    els.photoModal.classList.remove("hidden");
  }

  function getFilteredVideos() {
    const q = state.searchQuery.trim().toLowerCase();
    const list = state.allVideos.filter((v) => {
      const catMatch = state.selectedCategory === "All" || v.category === state.selectedCategory;
      const queryMatch =
        !q ||
        v.title.toLowerCase().includes(q) ||
        (v.description && v.description.toLowerCase().includes(q)) ||
        v.category.toLowerCase().includes(q);
      return catMatch && queryMatch;
    });
    if (state.sortBy === "popular") {
      return [...list].sort((a, b) => b.viewCount - a.viewCount || b.createdAt - a.createdAt);
    }
    return [...list].sort((a, b) => b.createdAt - a.createdAt);
  }

  function getFilteredFiles() {
    const q = state.searchQuery.trim().toLowerCase();
    return state.allFiles.filter((f) => {
      const catMatch = state.selectedFileCategory === "All" || f.category === state.selectedFileCategory;
      const queryMatch =
        !q ||
        f.title.toLowerCase().includes(q) ||
        f.originalFileName.toLowerCase().includes(q) ||
        f.category.toLowerCase().includes(q);
      return catMatch && queryMatch;
    });
  }

  function renderAll() {
    const vCount = state.allVideos.length;
    const fCount = state.allFiles.length;
    els.librarySummary.textContent = `${vCount} videos · ${fCount} photos, apps & files offline`;

    els.videosPortalView.classList.toggle("hidden", state.activePortal !== "videos");
    els.filesPortalView.classList.toggle("hidden", state.activePortal !== "files");

    if (state.activePortal === "videos") {
      const isFiltered = state.selectedCategory !== "All" || state.searchQuery.trim().length > 0;
      const history = getWatchHistory();
      const continueVideos = state.allVideos
        .filter((v) => {
          const h = history[v.id];
          return h && h.pos > 5 && h.dur > 0 && h.pos < h.dur - 5;
        })
        .sort((a, b) => (history[b.id]?.updatedAt || 0) - (history[a.id]?.updatedAt || 0));

      els.continueSection.classList.toggle("hidden", isFiltered || continueVideos.length === 0);
      if (!isFiltered && continueVideos.length > 0) {
        els.continueRow.innerHTML = "";
        continueVideos.slice(0, 8).forEach((v) => els.continueRow.appendChild(createVideoCard(v)));
      }

      els.recentSection.classList.toggle("hidden", isFiltered || vCount === 0);
      els.popularSection.classList.toggle("hidden", isFiltered || vCount === 0);

      if (!isFiltered && vCount > 0) {
        els.recentRow.innerHTML = "";
        [...state.allVideos]
          .sort((a, b) => b.createdAt - a.createdAt)
          .slice(0, 8)
          .forEach((v) => els.recentRow.appendChild(createVideoCard(v)));

        els.popularRow.innerHTML = "";
        [...state.allVideos]
          .sort((a, b) => b.viewCount - a.viewCount || b.createdAt - a.createdAt)
          .slice(0, 8)
          .forEach((v) => els.popularRow.appendChild(createVideoCard(v)));
      }

      const filtered = getFilteredVideos();
      els.videoGrid.innerHTML = "";
      els.emptyState.classList.toggle("hidden", filtered.length > 0);
      filtered.forEach((v) => els.videoGrid.appendChild(createVideoCard(v)));

      els.allVideosHeading.textContent =
        state.selectedCategory === "All" ? "All Videos" : state.selectedCategory;
    } else {
      const filteredFiles = getFilteredFiles();
      els.filesGrid.innerHTML = "";
      els.filesEmptyState.classList.toggle("hidden", filteredFiles.length > 0);
      filteredFiles.forEach((f) => els.filesGrid.appendChild(createSharedFileCard(f)));
      els.allFilesHeading.textContent =
        state.selectedFileCategory === "All"
          ? "Shared Photos, Apps & Files"
          : state.selectedFileCategory;
    }
  }

  function openPlayer(video) {
    state.currentVideo = video;
    els.playerSection.classList.remove("hidden");

    while (els.videoPlayer.firstChild) {
      els.videoPlayer.removeChild(els.videoPlayer.firstChild);
    }

    els.videoPlayer.src = withGuestToken(`/api/stream/${encodeURIComponent(video.id)}`);
    if (video.hasSubtitle) {
      const track = document.createElement("track");
      track.kind = "subtitles";
      track.label = "Subtitles";
      track.srclang = "en";
      track.default = true;
      track.src = withGuestToken(`/api/sub/${encodeURIComponent(video.id)}`);
      els.videoPlayer.appendChild(track);
    }

    els.videoPlayer.load();

    const saved = getWatchHistory()[video.id];
    if (saved && saved.pos > 5 && saved.dur > 0 && saved.pos < saved.dur - 5) {
      const onLoaded = () => {
        els.videoPlayer.currentTime = saved.pos;
        els.videoPlayer.removeEventListener("loadedmetadata", onLoaded);
      };
      els.videoPlayer.addEventListener("loadedmetadata", onLoaded);
    }

    els.videoPlayer.play().catch(() => {});

    els.playerTitle.textContent = video.title;
    els.playerCategory.textContent = video.category;
    els.playerSubBadge.classList.toggle("hidden", !video.hasSubtitle);
    els.playerViews.textContent = `${video.viewCount} views`;
    els.playerSize.textContent = formatBytes(video.sizeBytes);
    els.playerDate.textContent = formatDate(video.createdAt);
    els.playerDesc.textContent = video.description || "No description provided.";

    if (state.allowGuestDownload) {
      els.downloadCurrentBtn.href = withGuestToken(`/api/download/${encodeURIComponent(video.id)}`);
      els.downloadCurrentBtn.classList.remove("hidden");
    } else {
      els.downloadCurrentBtn.classList.add("hidden");
    }

    if (!state.countedViews.has(video.id)) {
      state.countedViews.add(video.id);
      fetch(`/api/videos/${encodeURIComponent(video.id)}/view`, {
        method: "POST",
        headers: authHeaders(),
      })
        .then(() => {
          video.viewCount += 1;
          els.playerViews.textContent = `${video.viewCount} views`;
        })
        .catch(() => {});
    }

    renderUpNext(video.id);
    window.scrollTo({ top: 0, behavior: "smooth" });
  }

  function renderUpNext(currentId) {
    els.upNextList.innerHTML = "";
    state.allVideos
      .filter((v) => v.id !== currentId)
      .slice(0, 10)
      .forEach((v) => {
        const item = document.createElement("div");
        item.className = "up-next-item";
        const img = document.createElement("img");
        img.src = v.hasThumbnail
          ? withGuestToken(`/api/thumb/${encodeURIComponent(v.id)}`)
          : fallbackThumbSvg();
        img.alt = v.title;
        const info = document.createElement("div");
        const t = document.createElement("div");
        t.className = "up-next-title";
        t.textContent = v.title;
        const m = document.createElement("div");
        m.className = "card-meta";
        m.textContent = `${v.category} · ${formatDuration(v.durationMs)}`;
        info.append(t, m);
        item.append(img, info);
        item.addEventListener("click", () => openPlayer(v));
        els.upNextList.appendChild(item);
      });
  }

  let lastSavedSec = 0;
  els.videoPlayer.addEventListener("timeupdate", () => {
    if (!state.currentVideo) return;
    const pos = Math.floor(els.videoPlayer.currentTime || 0);
    if (Math.abs(pos - lastSavedSec) >= 4) {
      lastSavedSec = pos;
      saveWatchProgress(state.currentVideo.id, pos, els.videoPlayer.duration || 0);
    }
  });

  els.videoPlayer.addEventListener("ended", () => {
    if (!state.currentVideo) return;
    saveWatchProgress(state.currentVideo.id, 0, els.videoPlayer.duration || 0);
    if (state.autoPlayNext) {
      const next = state.allVideos.find((v) => v.id !== state.currentVideo.id);
      if (next) openPlayer(next);
    }
  });

  els.modeVideosBtn.addEventListener("click", () => {
    state.activePortal = "videos";
    els.modeVideosBtn.classList.add("active");
    els.modeFilesBtn.classList.remove("active");
    renderCategories();
    renderAll();
  });

  els.modeFilesBtn.addEventListener("click", () => {
    state.activePortal = "files";
    els.modeFilesBtn.classList.add("active");
    els.modeVideosBtn.classList.remove("active");
    renderCategories();
    renderAll();
  });

  els.skipBackBtn.addEventListener("click", () => {
    els.videoPlayer.currentTime = Math.max(0, (els.videoPlayer.currentTime || 0) - 10);
  });

  els.skipFwdBtn.addEventListener("click", () => {
    els.videoPlayer.currentTime = Math.min(
      els.videoPlayer.duration || Infinity,
      (els.videoPlayer.currentTime || 0) + 10
    );
  });

  els.pipBtn.addEventListener("click", async () => {
    try {
      if (document.pictureInPictureElement) await document.exitPictureInPicture();
      else await els.videoPlayer.requestPictureInPicture();
    } catch {}
  });

  els.autoPlayBtn.addEventListener("click", () => {
    state.autoPlayNext = !state.autoPlayNext;
    els.autoPlayBtn.textContent = `Auto-Next: ${state.autoPlayNext ? "ON" : "OFF"}`;
    els.autoPlayBtn.classList.toggle("active", state.autoPlayNext);
  });

  els.brandHome.addEventListener("click", () => {
    state.selectedCategory = "All";
    state.selectedFileCategory = "All";
    state.searchQuery = "";
    els.searchInput.value = "";
    els.clearSearchBtn.classList.add("hidden");
    renderCategories();
    renderAll();
  });

  let searchTimer = null;
  els.searchInput.addEventListener("input", () => {
    const val = els.searchInput.value;
    els.clearSearchBtn.classList.toggle("hidden", val.length === 0);
    clearTimeout(searchTimer);
    searchTimer = setTimeout(() => {
      state.searchQuery = val;
      renderAll();
    }, 140);
  });

  els.clearSearchBtn.addEventListener("click", () => {
    els.searchInput.value = "";
    state.searchQuery = "";
    els.clearSearchBtn.classList.add("hidden");
    renderAll();
  });

  els.sortRecentBtn.addEventListener("click", () => {
    state.sortBy = "recent";
    els.sortRecentBtn.classList.add("active");
    els.sortPopularBtn.classList.remove("active");
    renderAll();
  });

  els.sortPopularBtn.addEventListener("click", () => {
    state.sortBy = "popular";
    els.sortPopularBtn.classList.add("active");
    els.sortRecentBtn.classList.remove("active");
    renderAll();
  });

  document.querySelectorAll(".speed-btn").forEach((btn) => {
    btn.addEventListener("click", () => {
      const rate = parseFloat(btn.dataset.speed || "1");
      els.videoPlayer.playbackRate = rate;
      document.querySelectorAll(".speed-btn").forEach((b) => b.classList.remove("active"));
      btn.classList.add("active");
    });
  });

  els.closePlayerBtn.addEventListener("click", () => {
    els.videoPlayer.pause();
    els.videoPlayer.removeAttribute("src");
    els.videoPlayer.load();
    state.currentVideo = null;
    els.playerSection.classList.add("hidden");
    renderAll();
  });

  els.closePhotoModal.addEventListener("click", () => {
    els.photoModal.classList.add("hidden");
    els.photoPreviewImg.removeAttribute("src");
  });

  els.pinForm.addEventListener("submit", async (e) => {
    e.preventDefault();
    els.pinError.classList.add("hidden");
    try {
      const res = await fetch("/api/guest/unlock", {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({ pin: els.roomPinInput.value }),
      });
      const data = await res.json();
      if (!res.ok) {
        els.pinError.textContent = data.error || "Incorrect PIN";
        els.pinError.classList.remove("hidden");
        return;
      }
      state.guestToken = data.token;
      storeGuestToken(data.token);
      els.roomPinInput.value = "";
      els.pinModal.classList.add("hidden");
      await fetchLibrary();
    } catch {
      els.pinError.textContent = "Server error";
      els.pinError.classList.remove("hidden");
    }
  });

  els.requestBtn.addEventListener("click", () => {
    els.reqStatus.classList.add("hidden");
    els.requestModal.classList.remove("hidden");
  });

  els.closeRequestModal.addEventListener("click", () => {
    els.requestModal.classList.add("hidden");
  });

  els.requestForm.addEventListener("submit", async (e) => {
    e.preventDefault();
    els.reqStatus.classList.add("hidden");
    try {
      const res = await fetch("/api/requests", {
        method: "POST",
        headers: authHeaders({ "Content-Type": "application/json" }),
        body: JSON.stringify({
          senderName: els.reqNameInput.value.trim(),
          message: els.reqMsgInput.value.trim(),
        }),
      });
      if (!res.ok) {
        const d = await res.json().catch(() => ({}));
        els.reqStatus.className = "error-text";
        els.reqStatus.textContent = d.error || "Could not send request";
        els.reqStatus.classList.remove("hidden");
        return;
      }
      els.reqMsgInput.value = "";
      els.reqStatus.className = "status-msg";
      els.reqStatus.textContent = "Request sent to host phone!";
      els.reqStatus.classList.remove("hidden");
      setTimeout(() => els.requestModal.classList.add("hidden"), 900);
    } catch {
      els.reqStatus.className = "error-text";
      els.reqStatus.textContent = "Connection error";
      els.reqStatus.classList.remove("hidden");
    }
  });

  init();
})();
