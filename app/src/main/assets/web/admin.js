(() => {
  const state = {
    token: null, // In-memory Bearer token only
    username: null,
    allowGuestDownload: true,
    editingVideoId: null,
  };

  const els = {
    adminSignOutBtn: document.getElementById("adminSignOutBtn"),
    adminLoginSection: document.getElementById("adminLoginSection"),
    adminDashboardSection: document.getElementById("adminDashboardSection"),
    adminLoginForm: document.getElementById("adminLoginForm"),
    adminUserInput: document.getElementById("adminUserInput"),
    adminPassInput: document.getElementById("adminPassInput"),
    adminLoginError: document.getElementById("adminLoginError"),

    statVideos: document.getElementById("statVideos"),
    statFiles: document.getElementById("statFiles"),
    statServed: document.getElementById("statServed"),
    statFree: document.getElementById("statFree"),
    toggleGuestDownloadBtn: document.getElementById("toggleGuestDownloadBtn"),
    customHostForm: document.getElementById("customHostForm"),
    customHostInput: document.getElementById("customHostInput"),
    customHostStatus: document.getElementById("customHostStatus"),

    videoUploadForm: document.getElementById("videoUploadForm"),
    videoFileInput: document.getElementById("videoFileInput"),
    videoTitleInput: document.getElementById("videoTitleInput"),
    videoCatInput: document.getElementById("videoCatInput"),
    videoDescInput: document.getElementById("videoDescInput"),
    videoProgressWrap: document.getElementById("videoProgressWrap"),
    videoProgressBar: document.getElementById("videoProgressBar"),
    videoProgressText: document.getElementById("videoProgressText"),
    videoUploadStatus: document.getElementById("videoUploadStatus"),

    sharedFileUploadForm: document.getElementById("sharedFileUploadForm"),
    sharedFileInput: document.getElementById("sharedFileInput"),
    sharedTitleInput: document.getElementById("sharedTitleInput"),
    sharedCatSelect: document.getElementById("sharedCatSelect"),
    fileProgressWrap: document.getElementById("fileProgressWrap"),
    fileProgressBar: document.getElementById("fileProgressBar"),
    fileProgressText: document.getElementById("fileProgressText"),
    fileUploadStatus: document.getElementById("fileUploadStatus"),

    adminVideosList: document.getElementById("adminVideosList"),
    adminFilesList: document.getElementById("adminFilesList"),
    adminDevicesList: document.getElementById("adminDevicesList"),
    adminRequestsList: document.getElementById("adminRequestsList"),

    editModal: document.getElementById("editModal"),
    closeEditModal: document.getElementById("closeEditModal"),
    editVideoForm: document.getElementById("editVideoForm"),
    editTitleInput: document.getElementById("editTitleInput"),
    editCategoryInput: document.getElementById("editCategoryInput"),
    editDescInput: document.getElementById("editDescInput"),
    editError: document.getElementById("editError"),
  };

  function authHeaders(extra = {}) {
    return {
      ...extra,
      Authorization: `Bearer ${state.token}`,
    };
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

  function setSignedInUi(signedIn) {
    els.adminLoginSection.classList.toggle("hidden", signedIn);
    els.adminDashboardSection.classList.toggle("hidden", !signedIn);
    els.adminSignOutBtn.classList.toggle("hidden", !signedIn);
  }

  async function refreshDashboard() {
    if (!state.token) return;
    try {
      const [overviewRes, videosRes, filesRes] = await Promise.all([
        fetch("/api/admin/overview", { headers: authHeaders() }),
        fetch("/api/videos", { headers: authHeaders() }),
        fetch("/api/files", { headers: authHeaders() }),
      ]);
      if (overviewRes.status === 401) {
        state.token = null;
        setSignedInUi(false);
        return;
      }
      const overview = await overviewRes.json();
      const videos = await videosRes.json();
      const files = await filesRes.json();

      state.allowGuestDownload = Boolean(overview.allowGuestDownload);
      els.statVideos.textContent = String(overview.totalVideos ?? 0);
      els.statFiles.textContent = String(overview.totalFiles ?? 0);
      els.statServed.textContent = formatBytes(overview.bytesServed ?? 0);
      els.statFree.textContent = formatBytes(overview.freeBytes ?? 0);
      els.toggleGuestDownloadBtn.textContent = `Downloads: ${state.allowGuestDownload ? "ON" : "OFF"}`;
      if (overview.customHostName && document.activeElement !== els.customHostInput) {
        els.customHostInput.value = overview.customHostName;
      }

      renderVideosList(videos);
      renderFilesList(files);
      renderDevicesList(overview.devices || []);
      renderRequestsList(overview.requests || []);
    } catch {}
  }

  function renderVideosList(videos) {
    els.adminVideosList.innerHTML = "";
    if (videos.length === 0) {
      const p = document.createElement("p");
      p.className = "muted-label";
      p.textContent = "No videos uploaded yet.";
      els.adminVideosList.appendChild(p);
      return;
    }
    videos.forEach((v) => {
      const row = document.createElement("div");
      row.className = "admin-list-row";
      const left = document.createElement("div");
      const title = document.createElement("div");
      title.style.fontWeight = "600";
      title.textContent = v.title;
      const meta = document.createElement("div");
      meta.className = "muted-label";
      meta.textContent = `${v.category} · ${formatBytes(v.sizeBytes)} · ${v.viewCount} views`;
      left.append(title, meta);

      const actions = document.createElement("div");
      actions.className = "row-actions";
      const editBtn = document.createElement("button");
      editBtn.type = "button";
      editBtn.className = "btn-mini";
      editBtn.textContent = "Edit";
      editBtn.addEventListener("click", () => {
        state.editingVideoId = v.id;
        els.editTitleInput.value = v.title;
        els.editCategoryInput.value = v.category;
        els.editDescInput.value = v.description || "";
        els.editError.classList.add("hidden");
        els.editModal.classList.remove("hidden");
      });

      const delBtn = document.createElement("button");
      delBtn.type = "button";
      delBtn.className = "btn-mini";
      delBtn.style.color = "#FF5252";
      delBtn.textContent = "Delete";
      delBtn.addEventListener("click", async () => {
        if (!confirm(`Delete "${v.title}"?`)) return;
        const r = await fetch(`/api/admin/videos/${encodeURIComponent(v.id)}`, {
          method: "DELETE",
          headers: authHeaders(),
        });
        if (r.ok) await refreshDashboard();
      });
      actions.append(editBtn, delBtn);
      row.append(left, actions);
      els.adminVideosList.appendChild(row);
    });
  }

  function renderFilesList(files) {
    els.adminFilesList.innerHTML = "";
    if (files.length === 0) {
      const p = document.createElement("p");
      p.className = "muted-label";
      p.textContent = "No shared photos, apps, or files uploaded yet.";
      els.adminFilesList.appendChild(p);
      return;
    }
    files.forEach((f) => {
      const row = document.createElement("div");
      row.className = "admin-list-row";
      const left = document.createElement("div");
      const title = document.createElement("div");
      title.style.fontWeight = "600";
      title.textContent = f.title;
      const meta = document.createElement("div");
      meta.className = "muted-label";
      meta.textContent = `${f.category} · ${f.originalFileName} · ${formatBytes(f.sizeBytes)}`;
      left.append(title, meta);

      const actions = document.createElement("div");
      actions.className = "row-actions";
      const dl = document.createElement("button");
      dl.type = "button";
      dl.className = "btn-mini";
      dl.textContent = "Download";
      dl.addEventListener("click", async () => {
        try {
          const res = await fetch(`/api/files/${encodeURIComponent(f.id)}/download`, {
            headers: authHeaders(),
          });
          if (!res.ok) return;
          const blob = await res.blob();
          const objUrl = URL.createObjectURL(blob);
          const a = document.createElement("a");
          a.href = objUrl;
          a.download = f.originalFileName || "download";
          document.body.appendChild(a);
          a.click();
          a.remove();
          setTimeout(() => URL.revokeObjectURL(objUrl), 5000);
        } catch {}
      });

      const delBtn = document.createElement("button");
      delBtn.type = "button";
      delBtn.className = "btn-mini";
      delBtn.style.color = "#FF5252";
      delBtn.textContent = "Delete";
      delBtn.addEventListener("click", async () => {
        if (!confirm(`Delete "${f.title}"?`)) return;
        const r = await fetch(`/api/admin/files/${encodeURIComponent(f.id)}`, {
          method: "DELETE",
          headers: authHeaders(),
        });
        if (r.ok) await refreshDashboard();
      });

      actions.append(dl, delBtn);
      row.append(left, actions);
      els.adminFilesList.appendChild(row);
    });
  }

  function renderDevicesList(devices) {
    els.adminDevicesList.innerHTML = "";
    if (devices.length === 0) {
      const p = document.createElement("p");
      p.className = "muted-label";
      p.textContent = "No devices connected yet.";
      els.adminDevicesList.appendChild(p);
      return;
    }
    devices.forEach((d) => {
      const row = document.createElement("div");
      row.className = "admin-list-row";
      const left = document.createElement("div");
      const name = document.createElement("div");
      name.style.fontWeight = "600";
      name.textContent = `${d.deviceName || d.ip} (${d.ip})`;
      const meta = document.createElement("div");
      meta.className = "muted-label";
      meta.textContent = `${d.transport} · ${formatBytes(d.bytesStreamed)} · ${d.requestCount} requests`;
      left.append(name, meta);

      const btn = document.createElement("button");
      btn.type = "button";
      btn.className = "btn-mini";
      btn.style.color = d.isBlocked ? "#00E5FF" : "#FF5252";
      btn.textContent = d.isBlocked ? "Unblock" : "Block";
      btn.addEventListener("click", async () => {
        await fetch("/api/admin/devices/block", {
          method: "POST",
          headers: authHeaders({ "Content-Type": "application/json" }),
          body: JSON.stringify({ ip: d.ip, blocked: !d.isBlocked }),
        });
        await refreshDashboard();
      });

      row.append(left, btn);
      els.adminDevicesList.appendChild(row);
    });
  }

  function renderRequestsList(requests) {
    els.adminRequestsList.innerHTML = "";
    if (requests.length === 0) {
      const p = document.createElement("p");
      p.className = "muted-label";
      p.textContent = "No guest requests.";
      els.adminRequestsList.appendChild(p);
      return;
    }
    requests.forEach((r) => {
      const row = document.createElement("div");
      row.className = "admin-list-row";
      const left = document.createElement("div");
      const msg = document.createElement("div");
      msg.style.fontWeight = "600";
      msg.textContent = `${r.senderName}: ${r.message}`;
      const meta = document.createElement("div");
      meta.className = "muted-label";
      meta.textContent = r.isResolved ? "Resolved" : "Pending";
      left.append(msg, meta);

      const actions = document.createElement("div");
      actions.className = "row-actions";
      const resBtn = document.createElement("button");
      resBtn.type = "button";
      resBtn.className = "btn-mini";
      resBtn.textContent = r.isResolved ? "Reopen" : "Done";
      resBtn.addEventListener("click", async () => {
        await fetch(`/api/admin/requests/${encodeURIComponent(r.id)}/resolve`, {
          method: "POST",
          headers: authHeaders({ "Content-Type": "application/json" }),
          body: JSON.stringify({ resolved: !r.isResolved }),
        });
        await refreshDashboard();
      });

      const delBtn = document.createElement("button");
      delBtn.type = "button";
      delBtn.className = "btn-mini";
      delBtn.style.color = "#FF5252";
      delBtn.textContent = "Delete";
      delBtn.addEventListener("click", async () => {
        await fetch(`/api/admin/requests/${encodeURIComponent(r.id)}`, {
          method: "DELETE",
          headers: authHeaders(),
        });
        await refreshDashboard();
      });

      actions.append(resBtn, delBtn);
      row.append(left, actions);
      els.adminRequestsList.appendChild(row);
    });
  }

  function streamUploadWithProgress(url, file, progressWrap, progressBar, progressText, statusEl, onDone) {
    progressWrap.classList.remove("hidden");
    statusEl.classList.add("hidden");
    progressBar.style.width = "0%";
    progressText.textContent = "0%";

    const xhr = new XMLHttpRequest();
    xhr.open("POST", url, true);
    xhr.setRequestHeader("Authorization", `Bearer ${state.token}`);
    xhr.setRequestHeader("Content-Type", file.type || "application/octet-stream");

    xhr.upload.onprogress = (ev) => {
      if (ev.lengthComputable && ev.total > 0) {
        const pct = Math.min(100, Math.round((ev.loaded / ev.total) * 100));
        progressBar.style.width = `${pct}%`;
        progressText.textContent = `Uploading ${pct}% (${formatBytes(ev.loaded)} / ${formatBytes(ev.total)})`;
      }
    };

    xhr.onload = async () => {
      progressWrap.classList.add("hidden");
      let data = {};
      try {
        data = JSON.parse(xhr.responseText || "{}");
      } catch {}
      if (xhr.status >= 200 && xhr.status < 300) {
        statusEl.className = "status-msg";
        statusEl.textContent = `Uploaded successfully: ${data.title || file.name}`;
        statusEl.classList.remove("hidden");
        await refreshDashboard();
        onDone(true);
      } else {
        statusEl.className = "error-text";
        statusEl.textContent = data.error || `Upload failed (HTTP ${xhr.status})`;
        statusEl.classList.remove("hidden");
        onDone(false);
      }
    };

    xhr.onerror = () => {
      progressWrap.classList.add("hidden");
      statusEl.className = "error-text";
      statusEl.textContent = "Network connection failed during upload.";
      statusEl.classList.remove("hidden");
      onDone(false);
    };

    xhr.send(file);
  }

  els.adminLoginForm.addEventListener("submit", async (e) => {
    e.preventDefault();
    els.adminLoginError.classList.add("hidden");
    try {
      const res = await fetch("/api/admin/login", {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({
          username: els.adminUserInput.value.trim(),
          password: els.adminPassInput.value,
        }),
      });
      const data = await res.json();
      if (!res.ok) {
        els.adminLoginError.textContent = data.error || "Invalid credentials";
        els.adminLoginError.classList.remove("hidden");
        return;
      }
      state.token = data.token;
      state.username = data.username;
      els.adminPassInput.value = "";
      setSignedInUi(true);
      await refreshDashboard();
    } catch {
      els.adminLoginError.textContent = "Server error";
      els.adminLoginError.classList.remove("hidden");
    }
  });

  els.adminSignOutBtn.addEventListener("click", async () => {
    if (state.token) {
      await fetch("/api/admin/logout", {
        method: "POST",
        headers: authHeaders(),
      }).catch(() => {});
    }
    state.token = null;
    state.username = null;
    setSignedInUi(false);
  });

  els.toggleGuestDownloadBtn.addEventListener("click", async () => {
    const nextVal = !state.allowGuestDownload;
    const res = await fetch("/api/admin/settings", {
      method: "POST",
      headers: authHeaders({ "Content-Type": "application/json" }),
      body: JSON.stringify({ allowGuestDownload: nextVal }),
    });
    if (res.ok) await refreshDashboard();
  });

  if (els.customHostForm) {
    els.customHostForm.addEventListener("submit", async (e) => {
      e.preventDefault();
      els.customHostStatus.classList.add("hidden");
      const raw = els.customHostInput.value.trim();
      if (!raw || !state.token) return;
      try {
        const res = await fetch("/api/admin/settings", {
          method: "POST",
          headers: authHeaders({ "Content-Type": "application/json" }),
          body: JSON.stringify({ customHostName: raw }),
        });
        if (res.ok) {
          els.customHostStatus.className = "status-msg";
          els.customHostStatus.textContent = `Updated custom domain to http://${raw.toLowerCase().replace(/[^a-z0-9-]/g, "")}.srs`;
          els.customHostStatus.classList.remove("hidden");
          await refreshDashboard();
        } else {
          els.customHostStatus.className = "error-text";
          els.customHostStatus.textContent = "Could not update custom link.";
          els.customHostStatus.classList.remove("hidden");
        }
      } catch {
        els.customHostStatus.className = "error-text";
        els.customHostStatus.textContent = "Network error.";
        els.customHostStatus.classList.remove("hidden");
      }
    });
  }

  els.videoUploadForm.addEventListener("submit", (e) => {
    e.preventDefault();
    const file = els.videoFileInput.files && els.videoFileInput.files[0];
    if (!file || !state.token) return;
    const params = new URLSearchParams({
      filename: file.name,
      title: els.videoTitleInput.value.trim(),
      category: els.videoCatInput.value.trim() || "Movies",
      description: els.videoDescInput.value.trim(),
    });
    streamUploadWithProgress(
      `/api/admin/videos/upload?${params.toString()}`,
      file,
      els.videoProgressWrap,
      els.videoProgressBar,
      els.videoProgressText,
      els.videoUploadStatus,
      (ok) => {
        if (ok) els.videoUploadForm.reset();
      }
    );
  });

  els.sharedFileUploadForm.addEventListener("submit", (e) => {
    e.preventDefault();
    const file = els.sharedFileInput.files && els.sharedFileInput.files[0];
    if (!file || !state.token) return;
    const params = new URLSearchParams({
      filename: file.name,
      title: els.sharedTitleInput.value.trim(),
      category: els.sharedCatSelect.value,
    });
    streamUploadWithProgress(
      `/api/admin/files/upload?${params.toString()}`,
      file,
      els.fileProgressWrap,
      els.fileProgressBar,
      els.fileProgressText,
      els.fileUploadStatus,
      (ok) => {
        if (ok) els.sharedFileUploadForm.reset();
      }
    );
  });

  els.closeEditModal.addEventListener("click", () => els.editModal.classList.add("hidden"));

  els.editVideoForm.addEventListener("submit", async (e) => {
    e.preventDefault();
    if (!state.editingVideoId || !state.token) return;
    try {
      const res = await fetch(`/api/admin/videos/${encodeURIComponent(state.editingVideoId)}/edit`, {
        method: "POST",
        headers: authHeaders({ "Content-Type": "application/json" }),
        body: JSON.stringify({
          title: els.editTitleInput.value.trim(),
          category: els.editCategoryInput.value.trim(),
          description: els.editDescInput.value.trim(),
        }),
      });
      if (!res.ok) {
        const d = await res.json().catch(() => ({}));
        els.editError.textContent = d.error || "Update failed";
        els.editError.classList.remove("hidden");
        return;
      }
      els.editModal.classList.add("hidden");
      await refreshDashboard();
    } catch {
      els.editError.textContent = "Network error";
      els.editError.classList.remove("hidden");
    }
  });
})();
