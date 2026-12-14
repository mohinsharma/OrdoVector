const API_BASE =
  window.location.port === "8080" ? "" : "http://localhost:8080";

const state = {
  data: null,
  statusFilter: "ALL",
  toastTimer: null,
};

function showToast(message, type = "success") {
  const el = document.getElementById("toast");
  el.textContent = message;
  el.className = `toast ${type}`;
  clearTimeout(state.toastTimer);
  state.toastTimer = setTimeout(() => {
    el.className = "toast hidden";
  }, 4200);
}

function escapeHtml(str) {
  return String(str ?? "")
    .replace(/&/g, "&amp;")
    .replace(/</g, "&lt;")
    .replace(/>/g, "&gt;")
    .replace(/"/g, "&quot;");
}

async function apiRequest(url, options = {}) {
  const res = await fetch(`${API_BASE}${url}`, {
    headers: { "Content-Type": "application/json" },
    ...options,
  });
  const body = await res.json().catch(() => ({}));
  if (!res.ok) {
    throw new Error(body.error || `Request failed (${res.status})`);
  }
  return body;
}

async function refreshState() {
  try {
    const data = await apiRequest("/api/state");
    state.data = data;
    render(data);
  } catch (err) {
    const dbBadge = document.getElementById("dbBadge");
    dbBadge.textContent = "Start start-server.bat";
    dbBadge.className = "pill pill-warn";
  }
}

function render(data) {
  // Header badges
  const dbBadge = document.getElementById("dbBadge");
  dbBadge.textContent = data.dbConnected ? "MySQL Connected" : "MySQL Disconnected";
  dbBadge.className = data.dbConnected ? "pill pill-ok" : "pill pill-warn";

  const dbBanner = document.getElementById("dbBanner");
  const dbErr = document.getElementById("dbErrorText");
  if (!data.dbConnected) {
    dbErr.textContent = data.dbError || "Not connected to MySQL.";
    if (dbBanner.dataset.userClosed !== "1") {
      dbBanner.classList.remove("hidden");
    }
  } else {
    dbErr.textContent = `Connected to ${data.dbConfig.host}:${data.dbConfig.port}/${data.dbConfig.database}`;
  }

  const schedBadge = document.getElementById("schedulerBadge");
  schedBadge.textContent = data.schedulerRunning ? "Scheduler Running…" : "Scheduler Idle";
  schedBadge.className = data.schedulerRunning ? "pill pill-running" : "pill pill-idle";

  const startBtn = document.getElementById("btnStartScheduler");
  startBtn.disabled = data.schedulerRunning || data.summary.pending === 0;
  startBtn.textContent = data.schedulerRunning
    ? "Scheduler Running…"
    : "Start Job Scheduler";

  // KPIs
  const s = data.summary;
  const vramPct = s.totalVRAM > 0 ? Math.round((s.usedVRAM / s.totalVRAM) * 100) : 0;
  document.getElementById("kpiVram").textContent = `${s.usedVRAM} / ${s.totalVRAM} GB`;
  document.getElementById("kpiVramBar").style.width = `${vramPct}%`;
  document.getElementById("kpiPending").textContent = s.pending;
  document.getElementById("kpiRunning").textContent = s.running;
  document.getElementById("kpiCompleted").textContent = s.completed;
  document.getElementById("kpiFailed").textContent = s.failed;

  // Workstations
  document.getElementById("wsCount").textContent = `${data.workstations.length} nodes`;
  const wsGrid = document.getElementById("workstationGrid");
  if (!data.workstations.length) {
    wsGrid.innerHTML = `<p class="muted">No workstations registered.</p>`;
  } else {
    wsGrid.innerHTML = data.workstations
      .map((ws) => {
        const pct = ws.totalVRAM > 0 ? Math.round((ws.usedVRAM / ws.totalVRAM) * 100) : 0;
        return `
          <div class="ws-card">
            <div class="ws-top">
              <span class="ws-id">${escapeHtml(ws.workstationId)} · ${escapeHtml(ws.workstationName)}</span>
              <span class="badge status-${escapeHtml(ws.status)}">${escapeHtml(ws.status)}</span>
            </div>
            <div class="ws-model">${escapeHtml(ws.gpuModel)}</div>
            <div class="ws-vram">
              <span>${ws.usedVRAM} GB used</span>
              <span class="muted">${ws.availableVRAM} / ${ws.totalVRAM} GB free</span>
            </div>
            <div class="progress-track">
              <div class="progress-fill" style="width:${pct}%"></div>
            </div>
          </div>`;
      })
      .join("");
  }

  // Student dropdown (preserve selected value)
  const select = document.getElementById("jobStudentSelect");
  const prev = select.value;
  if (!data.students.length) {
    select.innerHTML = `<option value="">No students registered — add one first</option>`;
  } else {
    select.innerHTML = data.students
      .map(
        (st) =>
          `<option value="${escapeHtml(st.studentId)}">${escapeHtml(st.studentId)} — ${escapeHtml(st.studentName)}</option>`
      )
      .join("");
    if (prev && data.students.some((st) => st.studentId === prev)) {
      select.value = prev;
    }
  }

  // Activity log
  const logEl = document.getElementById("activityLog");
  logEl.innerHTML = (data.logs || [])
    .map((line) => `<li>${escapeHtml(line)}</li>`)
    .join("");

  // Pending Queue
  document.getElementById("pendingCount").textContent = `${data.pendingJobs.length} queued`;
  const pendingBody = document.getElementById("pendingTableBody");
  if (!data.pendingJobs.length) {
    pendingBody.innerHTML = `<tr><td colspan="8" class="empty-cell">No pending jobs in queue.</td></tr>`;
  } else {
    pendingBody.innerHTML = data.pendingJobs
      .map(
        (j) => `
        <tr>
          <td><strong>${escapeHtml(j.jobId)}</strong></td>
          <td>${escapeHtml(j.studentId)}</td>
          <td>${escapeHtml(j.jobName)}</td>
          <td><span class="badge prio-${escapeHtml(j.priority)}">${escapeHtml(j.priority)}</span></td>
          <td>${j.requiredVRAM} GB</td>
          <td>${j.executionTime}s</td>
          <td>${escapeHtml(j.submissionTime)}</td>
          <td><button class="btn-danger-sm" data-cancel="${escapeHtml(j.jobId)}" type="button">Cancel</button></td>
        </tr>`
      )
      .join("");
  }

  // All Jobs / History
  const filtered =
    state.statusFilter === "ALL"
      ? data.jobs
      : data.jobs.filter((j) => j.status === state.statusFilter);
  const jobsBody = document.getElementById("jobsTableBody");
  if (!filtered.length) {
    jobsBody.innerHTML = `<tr><td colspan="8" class="empty-cell">No jobs matching filter.</td></tr>`;
  } else {
    jobsBody.innerHTML = filtered
      .map(
        (j) => `
        <tr>
          <td><strong>${escapeHtml(j.jobId)}</strong></td>
          <td>${escapeHtml(j.studentId)}</td>
          <td>${escapeHtml(j.jobName)}</td>
          <td><span class="badge prio-${escapeHtml(j.priority)}">${escapeHtml(j.priority)}</span></td>
          <td>${j.requiredVRAM} GB</td>
          <td>${j.executionTime}s</td>
          <td><span class="badge status-${escapeHtml(j.status)}">${escapeHtml(j.status)}</span></td>
          <td>${escapeHtml(j.assignedWorkstationId)}</td>
        </tr>`
      )
      .join("");
  }
}

// Tabs
document.querySelectorAll(".tab").forEach((btn) => {
  btn.addEventListener("click", () => {
    const target = btn.dataset.tab;
    document.querySelectorAll(".tab").forEach((t) => t.classList.toggle("active", t === btn));
    document.querySelectorAll(".tab-panel").forEach((p) => {
      p.classList.toggle("active", p.dataset.panel === target);
    });
  });
});

// Forms
document.getElementById("submitJobForm").addEventListener("submit", async (e) => {
  e.preventDefault();
  const fd = new FormData(e.target);
  const payload = Object.fromEntries(fd.entries());
  try {
    await apiRequest("/api/jobs", { method: "POST", body: JSON.stringify(payload) });
    showToast(`Job ${payload.jobId} submitted to priority queue.`);
    e.target.jobId.value = "";
    e.target.jobName.value = "";
    await refreshState();
  } catch (err) {
    showToast(err.message, "error");
  }
});

document.getElementById("registerStudentForm").addEventListener("submit", async (e) => {
  e.preventDefault();
  const fd = new FormData(e.target);
  const payload = Object.fromEntries(fd.entries());
  try {
    await apiRequest("/api/students", { method: "POST", body: JSON.stringify(payload) });
    showToast(`Student ${payload.studentId.toUpperCase()} registered.`);
    e.target.reset();
    await refreshState();
  } catch (err) {
    showToast(err.message, "error");
  }
});

document.getElementById("registerWorkstationForm").addEventListener("submit", async (e) => {
  e.preventDefault();
  const fd = new FormData(e.target);
  const payload = Object.fromEntries(fd.entries());
  try {
    await apiRequest("/api/workstations", { method: "POST", body: JSON.stringify(payload) });
    showToast(`Workstation ${payload.workstationId} registered.`);
    e.target.reset();
    await refreshState();
  } catch (err) {
    showToast(err.message, "error");
  }
});

// Scheduler actions
document.getElementById("btnStartScheduler").addEventListener("click", async () => {
  const workers = parseInt(document.getElementById("workerCount").value, 10) || 2;
  try {
    await apiRequest("/api/scheduler/start", {
      method: "POST",
      body: JSON.stringify({ workers }),
    });
    showToast(`Scheduler launched with ${workers} worker thread(s).`);
    await refreshState();
  } catch (err) {
    showToast(err.message, "error");
  }
});

document.getElementById("btnLoadDemo").addEventListener("click", async () => {
  try {
    const res = await apiRequest("/api/demo", { method: "POST", body: "{}" });
    showToast(
      `Demo data loaded: +${res.addedStudents} students, +${res.addedWorkstations} workstations, +${res.addedJobs} jobs.`
    );
    await refreshState();
  } catch (err) {
    showToast(err.message, "error");
  }
});

document.getElementById("btnConcurrentDemo").addEventListener("click", async () => {
  try {
    const res = await apiRequest("/api/demo/concurrent", { method: "POST", body: "{}" });
    showToast(
      `Launched 3 StudentSubmissionThreads: +${res.addedJobs} jobs queued (includes OOM & Timeout failure tests).`
    );
    await refreshState();
  } catch (err) {
    showToast(err.message, "error");
  }
});

document.getElementById("btnToggleDb").addEventListener("click", () => {
  const banner = document.getElementById("dbBanner");
  const isHidden = banner.classList.toggle("hidden");
  banner.dataset.userClosed = isHidden ? "1" : "0";
});

document.getElementById("dbReconnectForm").addEventListener("submit", async (e) => {
  e.preventDefault();
  const fd = new FormData(e.target);
  const payload = Object.fromEntries(fd.entries());
  try {
    await apiRequest("/api/db/reconnect", { method: "POST", body: JSON.stringify(payload) });
    showToast("Connected to MySQL and loaded records!");
    document.getElementById("dbBanner").classList.add("hidden");
    document.getElementById("dbBanner").dataset.userClosed = "1";
    await refreshState();
  } catch (err) {
    showToast(err.message, "error");
  }
});

// Cancel pending job
document.getElementById("pendingTableBody").addEventListener("click", async (e) => {
  const btn = e.target.closest("[data-cancel]");
  if (!btn) return;
  const jobId = btn.dataset.cancel;
  try {
    await apiRequest("/api/jobs/cancel", {
      method: "POST",
      body: JSON.stringify({ jobId }),
    });
    showToast(`Cancelled job ${jobId}.`);
    await refreshState();
  } catch (err) {
    showToast(err.message, "error");
  }
});

// Filter
document.getElementById("statusFilter").addEventListener("change", (e) => {
  state.statusFilter = e.target.value;
  if (state.data) render(state.data);
});

// Initial load + live polling
refreshState();
setInterval(refreshState, 1000);
