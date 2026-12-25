import {
    durationBetweenTimes, durationLabel, isPlanOnly, maxDurationSeconds,
    scheduleEndTime, schedulePattern, scheduleWindow, timeParts, validateSchedules
} from "./schedules.js";

const pages = { overview: "Overview", "water-now": "Water Now", schedules: "Schedules", activity: "Activity", devices: "Devices" };
const availabilityLabels = { ONLINE: "Online", STALE: "No recent heartbeat", OFFLINE: "Offline", NEVER_SEEN: "Never connected" };
const configLabels = { APPLIED: "Applied", PENDING: "Sync queued", REJECTED: "Rejected" };
const commandNames = { OPEN_VALVE: "Start watering", CLOSE_VALVE: "Stop watering", SYNC_RTC: "Sync clock" };
const completedCommands = { OPEN_VALVE: "Watering started.", CLOSE_VALVE: "Watering stopped.", SYNC_RTC: "Clock synced." };
const commandLabels = { PENDING: "Queued", DELIVERED: "Awaiting reply", ACKED: "Confirmed", REJECTED: "Rejected", FAILED: "Failed", EXPIRED: "Expired" };
const runEndLabels = {
    TIMER: "Timer finished", STOP_REQUESTED: "Stopped by request", DISABLED: "Watering disabled",
    CLOCK_INVALID: "Clock unavailable", RESTART: "Interrupted by restart"
};

const state = {
    authenticated: false,
    page: "devices",
    navigationIndex: 0,
    restoringHistory: false,
    devices: [],
    selectedDeviceId: null,
    device: null,
    devicePanelOpen: false,
    deviceTab: "details",
    deviceDirty: false,
    deviceSaving: false,
    connectionTesting: false,
    connectionEditVersion: 0,
    config: null,
    configDraft: null,
    configDirty: false,
    configSaving: false,
    commands: [],
    runHistory: null,
    runHistoryDate: "",
    runHistoryBeforeId: null,
    runHistoryRequest: 0,
    sending: new Set(),
    pendingOpen: null,
    refreshRequest: 0,
    pollHandle: null,
    tickHandle: null
};

const $ = (id) => document.getElementById(id);
const menu = document.querySelector(".app-nav");
const pageLinks = document.querySelectorAll("a[data-page]");
const durationFields = [$("sched-hours"), $("sched-minutes"), $("sched-seconds")];
const manualDurationFields = makeDurationFields("manual-duration", 60);
const commandExpiryFields = makeDurationFields("command-ttl", 60);
const wateringLimitFields = makeDurationFields("cfg-max-duration", maxDurationSeconds);
const heartbeatFields = makeDurationFields("cfg-heartbeat", 60);
const deviceTabs = [...document.querySelectorAll("[data-device-tab]")];

function makeDurationFields(id, seconds) {
    const row = makeText("div", "duration-parts", "");
    const fields = ["Hours", "Minutes", "Seconds"].map((unit, index) => {
        const label = makeText("label", "field", "");
        const input = document.createElement("input");
        input.id = id + "-" + unit.toLowerCase();
        input.type = "number";
        input.inputMode = "numeric";
        input.min = 0;
        input.max = index === 0 ? 23 : 59;
        input.required = true;
        label.append(makeText("span", "", unit), input);
        row.append(label);
        return input;
    });
    $(id).append(row);
    writeDuration(fields, seconds);
    return fields;
}

function writeDuration(fields, seconds) {
    const parts = timeParts(seconds);
    fields.forEach((field, index) => { field.value = parts[index]; });
}

function readDuration(fields) {
    if (!fields.every((field) => field.validity.valid)) return NaN;
    const [hours, minutes, seconds] = fields.map((field) => field.valueAsNumber);
    return hours * 3600 + minutes * 60 + seconds;
}

function getCsrfToken() {
    const match = document.cookie.match(/(?:^|;\s*)XSRF-TOKEN=([^;]+)/);
    return match ? decodeURIComponent(match[1]) : null;
}

async function apiFetch(url, options = {}) {
    const method = (options.method || "GET").toUpperCase();
    const headers = { ...(options.headers || {}) };
    if (options.body !== undefined) {
        headers["Content-Type"] = "application/json";
    }
    if (method !== "GET" && method !== "HEAD") {
        const csrf = getCsrfToken();
        if (csrf) {
            headers["X-XSRF-TOKEN"] = csrf;
        }
    }

    const res = await fetch(url, {
        credentials: "same-origin",
        ...options,
        method,
        headers
    });

    if (res.status === 401 && !url.endsWith("/auth/login")) {
        showLoginView();
        throw new Error("Session expired. Please sign in again.");
    }

    const text = await res.text();
    const data = text ? JSON.parse(text) : null;
    if (!res.ok) {
        throw new Error(data?.message || `Request failed (${res.status})`);
    }
    return data;
}

function toast(message, isError = false) {
    const el = document.createElement("div");
    el.className = `toast${isError ? " error" : ""}`;
    el.textContent = message;
    $("toast-container").appendChild(el);
    setTimeout(() => el.remove(), 3800);
}

function formatDuration(sec) {
    const parts = timeParts(Math.max(0, Math.floor(sec || 0)));
    return parts.slice(parts[0] ? 0 : 1).map((part) => String(part).padStart(2, "0")).join(":");
}

function formatRelativeTime(iso) {
    if (!iso) return "Never";
    const diff = Math.max(0, Math.floor((Date.now() - new Date(iso).getTime()) / 1000));
    if (diff < 60) return `${diff}s ago`;
    if (diff < 3600) return `${Math.floor(diff / 60)}m ago`;
    return `${Math.floor(diff / 3600)}h ago`;
}

function formatClock(iso) {
    if (!iso) return "—";
    return new Date(iso).toLocaleString([], { month: "short", day: "numeric", hour: "numeric", minute: "2-digit" });
}

function availabilityPillClass(avail) {
    switch (avail) {
        case "ONLINE": return "pill pill-ok";
        case "STALE": return "pill pill-warn";
        case "OFFLINE": return "pill pill-err";
        default: return "pill pill-neutral";
    }
}

function statusPillClass(status) {
    switch (status) {
        case "APPLIED":
        case "ACKED": return "pill pill-ok";
        case "PENDING":
        case "DELIVERED": return "pill pill-info";
        case "EXPIRED": return "pill pill-warn";
        case "REJECTED":
        case "FAILED": return "pill pill-err";
        default: return "pill pill-neutral";
    }
}

function showMessage(id, message, isError = false) {
    const element = $(id);
    if (element.textContent !== message) element.textContent = message;
    element.classList.toggle("hidden", !message);
    element.classList.toggle("form-error", isError);
}

function showLoginView() {
    state.authenticated = false;
    state.devicePanelOpen = false;
    resetDeviceEdit();
    state.device = null;
    state.config = null;
    state.commands = [];
    resetRunHistory();
    state.configDirty = false;
    state.configDraft = null;
    ++state.refreshRequest;
    clearInterval(state.pollHandle);
    clearInterval(state.tickHandle);
    closeModal(false);
    $("app-view").classList.add("hidden");
    $("login-view").classList.remove("hidden");
}

async function startApp() {
    state.authenticated = true;
    $("login-view").classList.add("hidden");
    $("app-view").classList.remove("hidden");
    clearInterval(state.pollHandle);
    clearInterval(state.tickHandle);
    try {
        await loadDevices();
    } catch (error) {
        showMessage("page-error", error.message, true);
    }
    if (!state.authenticated) return;
    state.pollHandle = setInterval(() => refreshSelectedDevice().catch(() => {}), 5000);
    state.tickHandle = setInterval(updateCountdownUi, 1000);
}

function pagePath(page, deviceId) {
    return page === "devices" || !deviceId ? "/devices" : "/devices/" + encodeURIComponent(deviceId) + "/" + page;
}

function readRoute(preferredDevice) {
    const fallbackDevice = preferredDevice || history.state?.irrigationDevice || state.selectedDeviceId;
    const selected = state.devices.find((device) => device.deviceId === fallbackDevice) || state.devices[0];
    const path = location.pathname;
    const deviceRoute = path.match(/^\/devices\/([^/]+)\/(overview|water-now|schedules|activity)$/);
    if (deviceRoute) {
        const device = state.devices.find((item) => encodeURIComponent(item.deviceId) === deviceRoute[1]);
        if (device) return { page: deviceRoute[2], deviceId: device.deviceId };
    }
    return {
        page: selected && (path === "/" || path === "/index.html") ? "overview" : "devices",
        deviceId: selected?.deviceId || null
    };
}

function canLeavePage() {
    if (state.configSaving || state.deviceSaving) {
        toast("Saving changes. Please wait.");
        return false;
    }
    return (!state.configDirty && !state.deviceDirty) || window.confirm("Discard your unsaved changes?");
}

async function setRoute({ page, deviceId }, mode = "push") {
    const path = pagePath(page, deviceId);
    const oldDeviceId = state.selectedDeviceId;
    const routeChanged = state.page !== page || oldDeviceId !== deviceId;
    if (mode === "push" && !routeChanged) return;
    if (mode === "push" && !canLeavePage()) {
        $("device-select").value = oldDeviceId || "";
        return;
    }

    if (mode === "push" && location.pathname !== path) {
        state.navigationIndex++;
        history.pushState({ irrigationIndex: state.navigationIndex, irrigationDevice: deviceId }, "", path);
    } else {
        state.navigationIndex = history.state?.irrigationIndex ?? 0;
        history.replaceState({ irrigationIndex: state.navigationIndex, irrigationDevice: deviceId }, "", path);
    }

    if (routeChanged) {
        if (mode !== "replace" || activeModal?.id !== "register-modal") closeModal(false);
        state.configDraft = null;
        state.configDirty = false;
        state.devicePanelOpen = false;
        state.deviceTab = "details";
        resetDeviceEdit();
        showMessage("config-error-banner", "");
        showMessage("settings-error-banner", "");
    }
    if (oldDeviceId !== deviceId) {
        state.device = null;
        state.config = null;
        state.commands = [];
        resetRunHistory();
        showMessage("manual-feedback", "");
    }

    state.page = page;
    state.selectedDeviceId = deviceId;
    renderRoute();
    if (routeChanged && mode !== "replace") {
        window.scrollTo(0, 0);
        $("page-title").focus({ preventScroll: true });
    }

    try {
        await refreshSelectedDevice();
    } catch (error) {
        if (state.authenticated && state.selectedDeviceId === deviceId) showMessage("page-error", error.message, true);
    }
}

async function loadDevices(preferredDevice) {
    state.devices = await apiFetch("/api/v1/devices");
    renderDeviceSelector();
    await setRoute(readRoute(preferredDevice), "replace");
}

function renderDeviceSelector() {
    const select = $("device-select");
    select.replaceChildren();
    for (const device of state.devices) select.add(new Option(device.displayName, device.deviceId));
    if (!state.devices.length) select.add(new Option("No controllers", ""));
    select.disabled = !state.devices.length;
    select.value = state.selectedDeviceId || "";
}

function renderRoute() {
    $("page-title").textContent = pages[state.page];
    document.title = pages[state.page] + " | Smart Irrigation";
    $("device-select").value = state.selectedDeviceId || "";
    showMessage("page-error", "");
    for (const link of pageLinks) {
        const page = link.dataset.page;
        link.href = pagePath(page, state.selectedDeviceId);
        if (menu.contains(link) && page === state.page) link.setAttribute("aria-current", "page");
        else link.removeAttribute("aria-current");
        if (page !== "devices" && !state.selectedDeviceId) {
            link.setAttribute("aria-disabled", "true");
            link.tabIndex = -1;
        } else {
            link.removeAttribute("aria-disabled");
            link.removeAttribute("tabindex");
        }
    }
    for (const panel of document.querySelectorAll("[data-panel]")) {
        panel.classList.toggle("hidden", panel.dataset.panel !== state.page);
    }
    renderSelectedDevice();
    renderConfigMeta();
    prepareConfigDraft();
    if (state.page === "activity") {
        renderCommands();
        renderRunHistory();
    }
    if (state.page === "devices") renderDeviceList();
}

async function refreshSelectedDevice() {
    const deviceId = state.selectedDeviceId;
    if (!state.authenticated || !deviceId) return;
    const requestId = ++state.refreshRequest;
    const endpoint = "/api/v1/devices/" + encodeURIComponent(deviceId);
    const directory = state.page === "devices";
    const [snapshot, config, commands] = await Promise.all([
        apiFetch(directory ? "/api/v1/devices" : endpoint),
        apiFetch(endpoint + "/config"),
        apiFetch(endpoint + "/commands")
    ]);
    if (requestId !== state.refreshRequest || !state.authenticated || deviceId !== state.selectedDeviceId) return;
    const device = directory ? snapshot.find((item) => item.deviceId === deviceId) : snapshot;
    if (!device) return;

    const configChanged = state.config?.configVersion !== config.configVersion
        || JSON.stringify(state.config?.schedules) !== JSON.stringify(config.schedules);
    const commandsChanged = JSON.stringify(state.commands) !== JSON.stringify(commands);
    if (directory) {
        const previousOptions = state.devices.map(({deviceId, displayName}) => [deviceId, displayName]);
        state.devices = snapshot;
        const nextOptions = state.devices.map(({deviceId, displayName}) => [deviceId, displayName]);
        if (JSON.stringify(previousOptions) !== JSON.stringify(nextOptions)) renderDeviceSelector();
    } else {
        const controller = state.devices.find((item) => item.deviceId === deviceId);
        if (controller) Object.assign(controller, device);
    }
    state.device = device;
    state.config = config;
    state.commands = commands;

    showMessage("page-error", "");
    renderSelectedDevice();
    renderConfigMeta();
    if (configChanged && !state.configDirty && !state.configSaving) state.configDraft = null;
    prepareConfigDraft();
    if (state.page === "activity") {
        if (commandsChanged) renderCommands();
        if (state.runHistoryBeforeId === null || !state.runHistory) await refreshRunHistory();
    }
    if (state.page === "devices") renderDeviceList();
}

function renderSelectedDevice() {
    const device = state.device;
    const controller = state.devices.find((item) => item.deviceId === state.selectedDeviceId);
    const availability = device?.availability || controller?.availability;
    const valveOpen = device?.valveCommandedOpen === true;
    const availabilityPill = $("availability-pill");
    availabilityPill.className = availabilityPillClass(availability);
    availabilityPill.textContent = availabilityLabels[availability] || "";
    availabilityPill.classList.toggle("hidden", !availability);
    $("device-title").textContent = controller?.displayName || "Controller";
    $("device-subtitle").textContent = controller?.location || "";
    $("last-seen-label").textContent = device?.lastSeenAt ? "Last seen " + formatRelativeTime(device.lastSeenAt) : "No heartbeat yet";
    $("valve-state-badge").className = availabilityPillClass(valveOpen ? "ONLINE" : "");
    $("valve-state-badge").textContent = device ? (valveOpen ? "Commanded open" : "Commanded closed") : "Checking status";
    $("valve-hero").classList.toggle("active", valveOpen);
    const mode = valveOpen ? { MANUAL: "Manual", SCHEDULED: "Scheduled" }[device.wateringMode] || "Watering" : "Idle";
    $("valve-mode-text").textContent = valveOpen && device.activeScheduleId ? mode + " · Schedule " + device.activeScheduleId : mode;
    $("schedule-timezone").textContent = controller?.timezone ? "Controller time · " + controller.timezone : "";
    const scheduledRun = valveOpen && device?.wateringMode === "SCHEDULED";
    $("schedule-live-run").classList.toggle("hidden", !scheduledRun);
    if (scheduledRun) {
        $("schedule-live-elapsed").textContent = durationLabel(device.wateringElapsedSeconds) + " elapsed of "
            + durationLabel(device.wateringDurationSeconds) + " at last report";
    }
    $("rtc-tz").textContent = device?.timezone || "";
    $("rtc-time").textContent = device?.rtcDateTime?.replace("T", " ") || "Unavailable";
    $("rtc-status-text").textContent = device?.rtcAvailable ? (device.rtcTimeValid ? "Clock valid" : "Time invalid") : "Clock unavailable";
    $("net-ip").textContent = device?.lastIp || "Unavailable";
    $("net-signal").textContent = device?.wifiSsid
        ? device.wifiSsid + (device.signalStrength == null ? "" : " · " + device.signalStrength + " dBm") : "";
    $("sys-uptime").textContent = device?.uptimeSeconds == null ? "" : durationLabel(device.uptimeSeconds) + " uptime";
    $("sys-fw").textContent = device?.firmwareVersion ? "Firmware " + device.firmwareVersion : "";
    renderCommandControls();
    updateCountdownUi();
    if (state.page === "devices") renderDeviceSettings();
}

function renderCommandControls() {
    const deviceId = state.selectedDeviceId;
    const stopping = state.sending.has(deviceId + ":CLOSE_VALVE");
    const pendingStop = state.commands.some((command) =>
        command.type === "CLOSE_VALVE" && ["PENDING", "DELIVERED"].includes(command.status)
    );
    const valveOpen = state.device?.valveCommandedOpen;
    $("watering-banner").classList.toggle("hidden", !valveOpen && !pendingStop && !stopping);
    const status = stopping ? "Sending stop…" : pendingStop ? "Stop queued" : "Watering in progress";
    if ($("watering-banner-status").textContent !== status) $("watering-banner-status").textContent = status;
    $("btn-quick-stop").disabled = !deviceId || stopping;
    $("btn-close-valve").disabled = !deviceId || stopping;
    $("btn-open-valve").disabled = !state.device || valveOpen || stopping || pendingStop || state.sending.has(deviceId + ":OPEN_VALVE");
    $("btn-sync-rtc").disabled = !state.device || valveOpen || state.sending.has(deviceId + ":SYNC_RTC");
    const maxDuration = state.config?.maxWateringDurationSeconds ?? maxDurationSeconds;
    $("manual-limit").textContent = "Controller limit " + durationLabel(maxDuration);
    $("btn-manual-settings").classList.toggle("hidden", maxDuration >= maxDurationSeconds);
    for (const button of presetButtons) {
        button.classList.toggle("hidden", Number(button.dataset.duration) > maxDuration);
    }
}

function updateCountdownUi() {
    const device = state.device;
    const lastSeen = Date.parse(device?.lastSeenAt);
    const elapsed = Number.isFinite(lastSeen) ? Math.max(0, Math.floor((Date.now() - lastSeen) / 1000)) : 0;
    const remaining = device?.valveCommandedOpen ? Math.max(0, (device.wateringRemainingSeconds || 0) - elapsed) : 0;
    $("valve-countdown").textContent = formatDuration(remaining);
    $("watering-banner-countdown").textContent = device?.valveCommandedOpen
        ? (remaining > 0 ? formatDuration(remaining) + " remaining" : "Waiting for valve status") : "";
    const duration = device?.wateringDurationSeconds || 0;
    const progress = device?.valveCommandedOpen && duration > 0 ? Math.max(0, 1 - remaining / duration) : 0;
    $("valve-progress-bar").style.width = progress * 100 + "%";
}

function renderConfigMeta() {
    const config = state.config;
    const label = config?.configVersion ? configLabels[config.syncStatus] || config.syncStatus : "";
    $("cfg-version-summary").textContent = config
        ? "Desired v" + config.configVersion + " · Applied v" + config.appliedConfigVersion : "Unavailable";
    $("cfg-sync-status").textContent = config?.syncError ? label + " · " + config.syncError : label;
    $("config-sync-pill").className = statusPillClass(config?.syncStatus);
    $("config-sync-pill").classList.toggle("hidden", !label);
    $("config-sync-pill").textContent = label ? "Controller: " + label : "";
    const wateringOff = config && (!config.enabled || state.device?.appliedEnabled === false);
    $("watering-settings-notice").classList.toggle("hidden", !wateringOff);
    $("watering-settings-message").textContent = config?.enabled
        ? "Controller last reported watering off." : "Watering is off in controller settings.";
    if ((state.page === "schedules" || state.page === "devices") && !state.configDirty && !state.configSaving) {
        showMessage(configErrorId(), config?.syncError || "", true);
    }
}

function prepareConfigDraft() {
    if (state.page !== "schedules" && state.page !== "devices") return;
    if (state.config && !state.configDraft) {
        const { enabled, maxWateringDurationSeconds, heartbeatIntervalSeconds, schedules } = state.config;
        state.configDraft = { enabled, maxWateringDurationSeconds, heartbeatIntervalSeconds, schedules: (schedules || []).map((schedule) => ({ ...schedule })) };
        $("cfg-enabled").checked = enabled;
        writeDuration(wateringLimitFields, maxWateringDurationSeconds);
        writeDuration(heartbeatFields, heartbeatIntervalSeconds);
        if (state.page === "schedules") renderScheduleList();
    } else if (!state.configDraft && state.page === "schedules") {
        $("schedule-list").replaceChildren(makeText("p", "empty-state", "Loading schedules…"));
        $("schedule-planning-note").classList.add("hidden");
    }
    updateSaveControls();
}

function updateSaveControls() {
    const disabled = !state.configDraft || state.configSaving;
    $("schedule-fields").disabled = disabled;
    $("controller-settings-fields").disabled = disabled;
    $("btn-add-schedule").disabled = disabled;
    $("btn-save-config").disabled = disabled || !state.configDirty;
    $("btn-save-settings").disabled = disabled || !state.configDirty;
    $("btn-save-config").textContent = state.configSaving ? "Saving…" : "Save schedules";
    $("btn-save-settings").textContent = state.configSaving ? "Saving…" : "Save settings";
    $("unsaved-label").classList.toggle("hidden", !state.configDirty);
    $("settings-unsaved-label").classList.toggle("hidden", !state.configDirty);
    if (state.page === "devices") showScheduleImpact();
}

function showScheduleImpact() {
    const previous = state.config?.maxWateringDurationSeconds;
    const next = state.configDraft?.maxWateringDurationSeconds;
    const schedules = state.configDraft?.schedules || [];
    const affected = previous !== next && next >= 1 && next <= maxDurationSeconds
        ? schedules.filter((schedule) => schedule.enabled && isPlanOnly(schedule, previous) !== isPlanOnly(schedule, next)).length
        : 0;
    const label = affected === 1 ? "1 daily schedule" : affected + " daily schedules";
    showMessage("settings-schedule-impact", affected
        ? label + (next < previous ? " will become plan only." : " will sync with the new limit.")
        : "");
}

function configErrorId() {
    return state.page === "devices" ? "settings-error-banner" : "config-error-banner";
}

function markConfigDirty() {
    state.configDirty = true;
    showMessage(configErrorId(), "");
    updateSaveControls();
}

function makeText(tag, className, text) {
    const element = document.createElement(tag);
    element.className = className;
    element.textContent = text;
    return element;
}

function renderScheduleList() {
    const list = $("schedule-list");
    const { schedules, maxWateringDurationSeconds } = state.configDraft;
    const planned = (schedule) => isPlanOnly(schedule, maxWateringDurationSeconds);
    list.replaceChildren();
    $("schedule-planning-note").classList.toggle("hidden", !schedules.some(planned));
    if (!schedules.length) {
        list.append(makeText("p", "empty-state", "No schedules yet. Add a watering time to get started."));
    }
    schedules.forEach((schedule, index) => {
        const card = makeText("div", "schedule-item" + (schedule.enabled ? "" : " disabled"), "");
        const summary = document.createElement("div");
        summary.append(makeText("div", "schedule-pattern small", schedulePattern(schedule)),
            makeText("div", "schedule-time", scheduleWindow(schedule.startTime, schedule.durationSeconds)),
            makeText("div", "muted small", durationLabel(schedule.durationSeconds)));
        if (planned(schedule)) summary.append(makeText("span", "pill pill-neutral", "Plan only"));
        const paused = makeText("span", "pill pill-neutral", "Paused");
        paused.classList.toggle("hidden", schedule.enabled);
        summary.append(paused);
        const controls = makeText("div", "schedule-actions", "");
        const toggle = makeText("button", "btn btn-ghost btn-sm", schedule.enabled ? "Pause" : "Resume");
        toggle.type = "button";
        toggle.addEventListener("click", () => {
            schedule.enabled = !schedule.enabled;
            card.classList.toggle("disabled", !schedule.enabled);
            paused.classList.toggle("hidden", schedule.enabled);
            toggle.textContent = schedule.enabled ? "Pause" : "Resume";
            markConfigDirty();
        });
        const edit = makeText("button", "btn btn-ghost btn-sm", "Edit");
        edit.type = "button";
        edit.addEventListener("click", () => openScheduleModal(index));
        const remove = makeText("button", "btn btn-ghost btn-sm", "Remove");
        remove.type = "button";
        remove.addEventListener("click", () => {
            schedules.splice(index, 1);
            markConfigDirty();
            renderScheduleList();
            $("btn-add-schedule").focus();
        });
        controls.append(edit, toggle, remove);
        card.append(summary, controls);
        list.append(card);
    });
}

function renderDeviceList() {
    const list = $("controller-list");
    const focusedId = list.contains(document.activeElement) ? document.activeElement.dataset.deviceId : null;
    const search = $("device-search").value.trim().toLowerCase();
    const devices = state.devices.filter((device) =>
        [device.deviceId, device.displayName, device.location].some((value) => value?.toLowerCase().includes(search))
    );
    list.replaceChildren();
    if (!devices.length) {
        list.append(makeText("li", "empty-state", state.devices.length ? "No controllers match your search." : "No controllers yet."));
    }
    for (const device of devices) {
        const item = document.createElement("li");
        const button = makeText("button", "controller-choice", "");
        button.type = "button";
        button.dataset.deviceId = device.deviceId;
        button.setAttribute("aria-label", "Select " + device.displayName);
        if (device.deviceId === state.selectedDeviceId) button.setAttribute("aria-current", "true");
        const text = makeText("div", "controller-label", "");
        text.append(makeText("strong", "", device.displayName),
            makeText("span", "small muted", [device.deviceId, device.location].filter(Boolean).join(" · ")),
            makeText("span", "small muted", [device.lastIp, device.lastSeenAt ? formatRelativeTime(device.lastSeenAt) : null]
                .filter(Boolean).join(" · ")));
        button.append(text, makeText("span", availabilityPillClass(device.availability), availabilityLabels[device.availability] || ""));
        button.addEventListener("click", () => openDeviceSettings(device.deviceId));
        item.append(button);
        list.append(item);
        if (device.deviceId === focusedId) button.focus({ preventScroll: true });
    }
}

function resetDeviceEdit() {
    state.deviceDirty = false;
    clearConnectionTest();
    showMessage("device-details-error", "");
}

function clearConnectionTest() {
    ++state.connectionEditVersion;
    state.connectionTesting = false;
    showMessage("device-connection-feedback", "");
}

function renderDeviceSettings() {
    const device = state.device;
    $("devices-layout").classList.toggle("device-panel-open", state.devicePanelOpen && !!device);
    $("device-details").classList.toggle("hidden", !device);
    if (!device) return;

    $("details-title").textContent = device.displayName;
    $("details-id").textContent = device.deviceId;
    $("device-panel-status").className = availabilityPillClass(device.availability);
    $("device-panel-status").textContent = availabilityLabels[device.availability] || "";
    $("device-last-seen").textContent = device.lastSeenAt ? formatClock(device.lastSeenAt) : "Never";
    $("lan-target-ip").textContent = device.lanTargetIp || "No LAN target";
    for (const tab of deviceTabs) {
        const selected = tab.dataset.deviceTab === state.deviceTab;
        tab.setAttribute("aria-selected", String(selected));
        tab.tabIndex = selected ? 0 : -1;
        $(tab.getAttribute("aria-controls")).classList.toggle("hidden", !selected);
    }
    if (!state.deviceDirty && !state.deviceSaving) {
        $("device-display-name").value = device.displayName;
        $("device-location").value = device.location || "";
        $("device-ip-mode").value = device.lanIpOverride ? "fixed" : "automatic";
        $("device-fixed-ip").value = device.lanIpOverride || "";
    }
    updateDeviceEditControls();
}

function updateDeviceEditControls() {
    const fixed = $("device-ip-mode").value === "fixed";
    $("device-ip-field").classList.toggle("hidden", !fixed);
    $("device-fixed-ip").disabled = !fixed || state.deviceSaving;
    $("device-fixed-ip").required = fixed;
    for (const id of ["device-display-name", "device-location", "device-ip-mode"]) {
        $(id).disabled = state.deviceSaving;
    }
    $("btn-save-details").disabled = !state.deviceDirty || state.deviceSaving;
    $("btn-save-connection").disabled = !state.deviceDirty || state.deviceSaving;
    $("btn-test-connection").disabled = state.deviceSaving || state.connectionTesting;
    $("btn-test-connection").textContent = state.connectionTesting ? "Testing…" : "Test connection";
}

function selectDeviceTab(tab) {
    if (state.deviceTab === tab) return true;
    if (!canLeavePage()) return false;
    state.deviceTab = tab;
    state.configDraft = null;
    state.configDirty = false;
    resetDeviceEdit();
    renderDeviceSettings();
    renderConfigMeta();
    prepareConfigDraft();
    return true;
}

async function openDeviceSettings(deviceId, tab = "details") {
    if (!deviceId) return;
    await setRoute({ page: "devices", deviceId });
    if (state.page !== "devices" || state.selectedDeviceId !== deviceId || !selectDeviceTab(tab)) return;
    state.devicePanelOpen = true;
    renderDeviceSettings();
    $("details-title").focus({ preventScroll: true });
    if (matchMedia("(max-width: 760px)").matches) $("device-details").scrollIntoView();
}

async function saveDeviceEdit(tab, body) {
    if (!state.selectedDeviceId || state.deviceSaving) return;
    const errorId = tab === "details" ? "device-details-error" : "device-connection-feedback";
    const deviceId = state.selectedDeviceId;
    state.deviceSaving = true;
    updateDeviceEditControls();
    showMessage(errorId, "");
    try {
        const device = await apiFetch("/api/v1/devices/" + encodeURIComponent(deviceId) + "/" + tab, {
            method: "PUT",
            body: JSON.stringify(body)
        });
        if (!state.authenticated || state.selectedDeviceId !== deviceId) return;
        ++state.refreshRequest;
        state.device = device;
        state.devices = state.devices.map((item) => item.deviceId === deviceId ? device : item);
        state.deviceDirty = false;
        renderDeviceSelector();
        renderDeviceList();
        toast(tab === "details" ? "Controller details saved." : "Connection settings saved.");
    } catch (error) {
        showMessage(errorId, error.message, true);
    } finally {
        state.deviceSaving = false;
        renderSelectedDevice();
    }
}

const connectionResults = {
    CONNECTED: "Controller verified",
    WRONG_DEVICE: "A different controller answered",
    UNREACHABLE: "The address did not respond",
    INVALID_RESPONSE: "The address did not return a controller status",
    NO_ADDRESS: "The controller has not reported a private LAN address",
    DISABLED: "Direct LAN delivery is disabled on the server"
};

function connectionRequest() {
    return { fixedIp: $("device-ip-mode").value === "fixed" ? $("device-fixed-ip").value.trim() : null };
}

async function testDeviceConnection() {
    if (!state.selectedDeviceId || !$("device-connection-form").reportValidity() || state.connectionTesting) return;
    const body = connectionRequest();
    if (body.fixedIp === "") {
        showMessage("device-connection-feedback", "Enter a fixed IP address.", true);
        return;
    }
    const version = ++state.connectionEditVersion;
    state.connectionTesting = true;
    updateDeviceEditControls();
    showMessage("device-connection-feedback", "");
    try {
        const test = await apiFetch("/api/v1/devices/" + encodeURIComponent(state.selectedDeviceId) + "/connection/test", {
            method: "POST",
            body: JSON.stringify(body)
        });
        if (state.connectionEditVersion !== version) return;
        showMessage("device-connection-feedback", connectionResults[test.status]
            + (test.ipAddress ? " · " + test.ipAddress : ""), test.status !== "CONNECTED");
    } catch (error) {
        if (state.connectionEditVersion === version) showMessage("device-connection-feedback", error.message, true);
    } finally {
        if (state.connectionEditVersion === version) {
            state.connectionTesting = false;
            updateDeviceEditControls();
        }
    }
}

function commandMessage(command) {
    // The API encodes messages for HTML. Decode and insert them as plain text.
    const decoder = document.createElement("textarea");
    decoder.innerHTML = command.resultMessage || "";
    return decoder.value;
}

function commandOutcome(command, message) {
    if (command.status === "FAILED" && message.startsWith("ESP32 did not confirm")) return "Unconfirmed";
    return commandLabels[command.status] || command.status;
}

function commandFeedback(command, reason) {
    if (command.status === "ACKED") return completedCommands[command.type] || reason;
    const outcome = commandOutcome(command, reason);
    if (outcome === "Unconfirmed" && reason) return reason;
    return [commandNames[command.type], outcome, reason].filter(Boolean).join(" · ");
}

function renderCommands() {
    const list = $("command-list");
    list.replaceChildren();
    if (!state.commands.length) list.append(makeText("li", "empty-state", "No commands issued yet."));
    for (const command of state.commands) {
        const item = makeText("li", "command-item", "");
        const summary = document.createElement("div");
        const name = commandNames[command.type] || command.type;
        const detail = command.durationSeconds ? " · " + durationLabel(command.durationSeconds) : "";
        summary.append(makeText("strong", "", name + detail),
            makeText("p", "small muted", "Issued " + formatClock(command.createdAt)));
        const message = commandMessage(command);
        if (message) summary.append(makeText("p", "small", message));
        const outcome = makeText("div", "command-outcome", "");
        outcome.append(makeText("span", statusPillClass(command.status), commandOutcome(command, message)));
        if (command.ackedAt || command.expiresAt) {
            const timestamp = command.ackedAt ? formatClock(command.ackedAt) : "Expires " + formatClock(command.expiresAt);
            outcome.append(makeText("span", "small muted", timestamp));
        }
        item.append(summary, outcome);
        list.append(item);
    }
}

function resetRunHistory(beforeId = null) {
    ++state.runHistoryRequest;
    state.runHistory = null;
    state.runHistoryBeforeId = beforeId;
    showMessage("run-history-error", "");
}

async function refreshRunHistory() {
    if (state.page !== "activity" || !state.selectedDeviceId) return;
    const deviceId = state.selectedDeviceId;
    const requestId = ++state.runHistoryRequest;
    const params = new URLSearchParams();
    if (state.runHistoryDate) params.set("date", state.runHistoryDate);
    if (state.runHistoryBeforeId !== null) params.set("beforeId", state.runHistoryBeforeId);
    const isCurrent = () => requestId === state.runHistoryRequest && state.authenticated
        && state.page === "activity" && state.selectedDeviceId === deviceId;
    try {
        const history = await apiFetch("/api/v1/devices/" + encodeURIComponent(deviceId) + "/watering-runs?" + params);
        if (!isCurrent()) return;
        showMessage("run-history-error", "");
        if (JSON.stringify(state.runHistory) !== JSON.stringify(history)) {
            state.runHistory = history;
            renderRunHistory();
        }
    } catch (error) {
        if (isCurrent()) showMessage("run-history-error", error.message, true);
    }
}

function formatRunDuration(millis) {
    const parts = timeParts(Math.floor(millis / 1000)).map((value) => String(value).padStart(2, "0"));
    const fraction = millis % 1000;
    return parts.join(":") + (fraction ? "." + String(fraction).padStart(3, "0") : "");
}

function renderRunHistory() {
    const history = state.runHistory;
    $("run-history-date").value = state.runHistoryDate;
    $("btn-clear-run-date").classList.toggle("hidden", !state.runHistoryDate);
    $("btn-newest-runs").classList.toggle("hidden", !state.runHistoryBeforeId);
    $("btn-older-runs").classList.toggle("hidden", !history?.nextBeforeId);
    $("run-summary").classList.toggle("hidden", !history);

    const notices = [];
    if (history?.storageHealthy === false) notices.push("Controller log storage needs attention.");
    if (history?.droppedRuns > 0) notices.push("The controller reported " + history.droppedRuns + " runs it could not save.");
    showMessage("run-storage-notice", notices.join(" "));

    const list = $("run-history-list");
    list.replaceChildren();
    if (!history) {
        list.append(makeText("li", "empty-state", "Loading recorded runs…"));
        return;
    }
    $("run-count").textContent = history.runCount;
    $("run-total-time").textContent = formatRunDuration(history.recordedMillis);
    $("run-incomplete-count").textContent = history.incompleteRuns;
    if (!history.runs.length) {
        const empty = state.runHistoryDate ? "No runs recorded on this date." : "No watering runs have synced yet.";
        list.append(makeText("li", "empty-state", empty));
    }
    for (const {run, timezone, receivedAt} of history.runs) {
        const item = makeText("li", "command-item", "");
        const summary = document.createElement("div");
        const label = run.mode === "SCHEDULED" ? "Schedule " + run.scheduleId : "Manual watering";
        summary.append(makeText("strong", "", label),
            makeText("p", "small muted", "Opened " + (run.openedAt?.replace("T", " ") || "at an unknown time")),
            makeText("p", "small muted", "Closed " + (run.closedAt?.replace("T", " ") || "at an unknown time")),
            makeText("p", "small muted", (run.openedAt || run.closedAt ? timezone : "Synced " + formatClock(receivedAt))
                + " · Planned " + durationLabel(run.plannedSeconds)));
        const outcome = makeText("div", "command-outcome", "");
        const incomplete = run.endReason === "RESTART";
        const duration = run.elapsedMillis == null ? "Duration unavailable"
            : (incomplete ? "At least " : "") + formatRunDuration(run.elapsedMillis);
        outcome.append(makeText("strong", "run-duration", duration),
            makeText("span", incomplete ? "pill pill-warn" : "pill pill-neutral", runEndLabels[run.endReason]));
        item.append(summary, outcome);
        list.append(item);
    }
}

function showRunPage(beforeId = null) {
    resetRunHistory(beforeId);
    renderRunHistory();
    return refreshRunHistory();
}

async function issueCommand(type, payload = {}) {
    const deviceId = state.selectedDeviceId;
    const requestKey = deviceId + ":" + type;
    if (!deviceId || state.sending.has(requestKey)) return;
    state.sending.add(requestKey);
    renderCommandControls();
    const endpoint = "/api/v1/devices/" + encodeURIComponent(deviceId) + "/commands";
    try {
        const command = await apiFetch(endpoint, { method: "POST", body: JSON.stringify({ type, ...payload }) });
        const reason = commandMessage(command);
        const failed = ["REJECTED", "FAILED", "EXPIRED"].includes(command.status);
        const feedback = commandFeedback(command, reason);
        toast(feedback, failed);
        if (state.selectedDeviceId === deviceId) {
            if (type !== "SYNC_RTC") showMessage("manual-feedback", feedback, failed);
            state.commands = [command, ...state.commands.filter((item) => item.commandId !== command.commandId)];
            renderCommandControls();
            if (state.page === "activity") renderCommands();
            await refreshSelectedDevice().catch(() => {});
        }
    } catch (error) {
        toast(error.message, true);
        if (state.selectedDeviceId === deviceId && type !== "SYNC_RTC") showMessage("manual-feedback", error.message, true);
    } finally {
        state.sending.delete(requestKey);
        renderCommandControls();
    }
}

let activeModal = null;
let opener = null;

function showModal(id, focusId) {
    activeModal = $(id);
    opener = document.activeElement;
    $("app-view").inert = true;
    activeModal.classList.remove("hidden");
    $(focusId).focus();
}

function closeModal(restoreFocus = true) {
    if (!activeModal) return;
    activeModal.classList.add("hidden");
    $("app-view").inert = false;
    if (restoreFocus) opener?.focus();
    activeModal = null;
    opener = null;
    state.pendingOpen = null;
}

function openScheduleModal(index = -1) {
    if (!state.configDraft || state.configSaving) return;
    const schedules = state.configDraft.schedules;
    if (index < 0 && schedules.length >= 10) {
        toast("This controller can store up to 10 schedules.", true);
        return;
    }
    const schedule = schedules[index];
    showMessage("sched-error", "");
    $("sched-edit-index").value = index;
    $("schedule-modal-title").textContent = schedule ? "Edit schedule" : "Add schedule";
    $("sched-apply").textContent = schedule ? "Update in list" : "Add to list";
    $("sched-frequency").value = schedule?.frequency || "DAILY";
    $("sched-date").value = schedule?.date || "";
    for (const day of $("sched-weekdays").querySelectorAll("input")) {
        day.checked = schedule?.daysOfWeek?.includes(day.value) ?? false;
    }
    $("sched-time").value = schedule?.startTime || "07:00";
    const limit = state.configDraft.maxWateringDurationSeconds;
    setScheduleDuration(schedule?.durationSeconds ?? Math.min(300, limit));
    $("sched-raise-limit").checked = false;
    updateScheduleForm();
    updateScheduleTiming();
    showModal("schedule-modal", "sched-frequency");
}

function updateScheduleForm() {
    const frequency = $("sched-frequency").value;
    const weekly = frequency === "WEEKLY";
    const oneTime = frequency === "ONCE";
    $("sched-weekdays").classList.toggle("hidden", !weekly);
    $("sched-weekdays").disabled = !weekly;
    $("sched-date-field").classList.toggle("hidden", !oneTime);
    $("sched-date").disabled = !oneTime;
    $("sched-date").required = oneTime;
}

function setScheduleDuration(seconds) {
    writeDuration(durationFields, seconds);
}

function getScheduleDuration() {
    return readDuration(durationFields);
}

function draftLimitForSchedule(duration) {
    const configuredLimit = state.configDraft.maxWateringDurationSeconds;
    return $("sched-raise-limit").checked && !$("sched-raise-limit").disabled
        ? Math.max(configuredLimit, duration) : configuredLimit;
}

function updateScheduleTiming(fromEnd = false) {
    const start = $("sched-time");
    const end = $("sched-end-time");
    if (fromEnd && start.validity.valid && end.validity.valid) {
        setScheduleDuration(durationBetweenTimes(start.value, end.value));
    }
    const duration = getScheduleDuration();
    const frequency = $("sched-frequency").value;
    const schedule = { frequency, durationSeconds: duration };
    const currentLimit = state.configDraft.maxWateringDurationSeconds;
    const canRaise = frequency === "DAILY" && Number.isInteger(duration) && duration > currentLimit && duration <= maxDurationSeconds;
    $("sched-raise-limit").disabled = !canRaise;
    $("sched-raise-limit-field").classList.toggle("hidden", !canRaise);
    if (canRaise) {
        $("sched-raise-limit-label").textContent =
            "Raise controller limit to " + durationLabel(duration) + " and sync daily schedules within that limit";
    } else {
        $("sched-raise-limit").checked = false;
    }
    const configuredLimit = draftLimitForSchedule(duration);
    const planned = duration <= maxDurationSeconds && isPlanOnly(schedule, configuredLimit);
    const hint = "Planner limit " + durationLabel(maxDurationSeconds);
    $("sched-duration-limit").textContent = frequency === "DAILY"
        ? hint + " · Controller set to " + durationLabel(configuredLimit)
        : hint;
    const original = state.configDraft.schedules[Number($("sched-edit-index").value)];
    const replacing = original && !isPlanOnly(original, currentLimit);
    const reason = frequency === "DAILY" ? "Raise the controller limit to run this schedule."
        : "This schedule needs a controller update before it can run.";
    const planningMessage = replacing ? "Saving this change removes the previous daily run. " + reason : reason;
    showMessage("sched-planning-note", planned ? planningMessage : "");

    if (!start.validity.valid || (fromEnd && !end.validity.valid) || !durationFields.every((field) => field.validity.valid)) {
        if (!fromEnd) end.value = "";
        showMessage("sched-window", "");
        return;
    }

    const startTime = start.value.slice(0, 5);
    if (!fromEnd) end.value = scheduleEndTime(startTime, duration);
    if (duration === 0 || duration > maxDurationSeconds) {
        showMessage("sched-window", "Choose a duration from 1 second to " + durationLabel(maxDurationSeconds) + ".", true);
    } else {
        showMessage("sched-window", scheduleWindow(startTime, duration) + " · " + durationLabel(duration));
    }
}

for (const anchor of pageLinks) {
    anchor.addEventListener("click", (event) => {
        if (anchor.getAttribute("aria-disabled") === "true") {
            event.preventDefault();
            return;
        }
        if (event.button !== 0 || event.metaKey || event.ctrlKey || event.shiftKey || event.altKey) return;
        event.preventDefault();
        setRoute({ page: anchor.dataset.page, deviceId: state.selectedDeviceId });
    });
}

window.addEventListener("popstate", () => {
    if (!state.authenticated) return;
    if (state.restoringHistory) {
        state.restoringHistory = false;
        return;
    }
    const nextIndex = history.state?.irrigationIndex ?? 0;
    const offset = state.navigationIndex - nextIndex;
    if (offset && !canLeavePage()) {
        state.restoringHistory = true;
        history.go(offset);
        return;
    }
    setRoute(readRoute(), "pop");
});
window.addEventListener("beforeunload", (event) => {
    if (!state.configDirty && !state.deviceDirty) return;
    event.preventDefault();
    event.returnValue = "";
});

document.querySelectorAll("[data-close-modal]").forEach((button) => button.addEventListener("click", () => closeModal()));
document.addEventListener("keydown", (event) => {
    if (!activeModal) return;
    if (event.key === "Escape") closeModal();
    if (event.key !== "Tab") return;
    const inputs = [...activeModal.querySelectorAll("button:not(:disabled), input:not(:disabled), select:not(:disabled)")]
        .filter((element) => element.offsetWidth);
    const first = inputs[0];
    const last = inputs[inputs.length - 1];
    if (event.shiftKey && document.activeElement === first) {
        event.preventDefault();
        last.focus();
    } else if (!event.shiftKey && document.activeElement === last) {
        event.preventDefault();
        first.focus();
    }
});

$("login-form").addEventListener("submit", async (event) => {
    event.preventDefault();
    showMessage("login-error", "");
    try {
        await apiFetch("/api/v1/auth/login", {
            method: "POST",
            body: JSON.stringify({ username: $("login-username").value.trim(), password: $("login-password").value })
        });
        $("login-password").value = "";
        await startApp();
    } catch (error) {
        showMessage("login-error", error.message, true);
    }
});

$("btn-logout").addEventListener("click", async () => {
    if (!canLeavePage()) return;
    try {
        await apiFetch("/api/v1/auth/logout", { method: "POST" });
        showLoginView();
    } catch (error) {
        toast(error.message, true);
    }
});

$("device-select").addEventListener("change", (event) => {
    if (state.page === "devices") openDeviceSettings(event.target.value);
    else setRoute({ page: state.page, deviceId: event.target.value });
});

$("btn-refresh").addEventListener("click", async () => {
    try {
        if (state.page === "devices" || !state.selectedDeviceId) await loadDevices();
        else await refreshSelectedDevice();
    } catch (error) {
        showMessage("page-error", error.message, true);
    }
});

const presetButtons = document.querySelectorAll("[data-duration]");
function updatePresets() {
    const duration = readDuration(manualDurationFields);
    for (const button of presetButtons) {
        const selected = Number(button.dataset.duration) === duration;
        button.classList.toggle("active", selected);
        button.setAttribute("aria-pressed", String(selected));
    }
}
for (const button of presetButtons) {
    button.addEventListener("click", () => {
        writeDuration(manualDurationFields, Number(button.dataset.duration));
        updatePresets();
    });
}
$("manual-duration").addEventListener("input", updatePresets);

$("btn-open-valve").addEventListener("click", () => {
    const duration = readDuration(manualDurationFields);
    const expiry = readDuration(commandExpiryFields);
    const maxDuration = state.config?.maxWateringDurationSeconds ?? maxDurationSeconds;
    if (!Number.isFinite(duration) || duration < 1 || duration > maxDuration) {
        showMessage("manual-feedback", "Choose a duration from 1 sec to " + durationLabel(maxDuration) + ".", true);
        return;
    }
    if (!Number.isFinite(expiry) || expiry < 10 || expiry > 300) {
        $("command-ttl").closest("details").open = true;
        showMessage("manual-feedback", "Choose a queued start expiry from 10 sec to 5 min.", true);
        return;
    }
    state.pendingOpen = { durationSeconds: duration, ttlSeconds: expiry };
    $("confirm-open-text").textContent = "Start watering on " + state.device.displayName + " for " + durationLabel(duration) + "?";
    showModal("confirm-open-modal", "btn-confirm-open");
});
$("btn-confirm-open").addEventListener("click", () => {
    const payload = state.pendingOpen;
    closeModal();
    if (payload) issueCommand("OPEN_VALVE", payload);
});
for (const id of ["btn-close-valve", "btn-quick-stop"]) {
    $(id).addEventListener("click", () => issueCommand("CLOSE_VALVE", { ttlSeconds: 120 }));
}
$("btn-sync-rtc").addEventListener("click", () => issueCommand("SYNC_RTC", { ttlSeconds: 120 }));

$("run-history-date").addEventListener("change", (event) => {
    state.runHistoryDate = event.target.value;
    showRunPage();
});
$("btn-clear-run-date").addEventListener("click", () => {
    state.runHistoryDate = "";
    showRunPage();
});
$("btn-newest-runs").addEventListener("click", () => showRunPage());
$("btn-older-runs").addEventListener("click", () => {
    if (state.runHistory?.nextBeforeId) showRunPage(state.runHistory.nextBeforeId);
});

$("cfg-enabled").addEventListener("change", () => {
    state.configDraft.enabled = $("cfg-enabled").checked;
    markConfigDirty();
});
$("cfg-max-duration").addEventListener("input", () => {
    state.configDraft.maxWateringDurationSeconds = readDuration(wateringLimitFields);
    markConfigDirty();
});
$("cfg-heartbeat").addEventListener("input", () => {
    state.configDraft.heartbeatIntervalSeconds = readDuration(heartbeatFields);
    markConfigDirty();
});
$("btn-add-schedule").addEventListener("click", () => openScheduleModal());
async function openWateringSettings() {
    await openDeviceSettings(state.selectedDeviceId, "watering");
}

$("btn-watering-settings").addEventListener("click", openWateringSettings);
$("btn-manual-settings").addEventListener("click", openWateringSettings);

$("device-search").addEventListener("input", renderDeviceList);
$("btn-back-to-devices").addEventListener("click", () => {
    if (!canLeavePage()) return;
    state.devicePanelOpen = false;
    state.configDirty = false;
    state.configDraft = null;
    resetDeviceEdit();
    renderDeviceSettings();
    prepareConfigDraft();
    $("device-search").focus();
});

for (const tab of deviceTabs) {
    tab.addEventListener("click", () => selectDeviceTab(tab.dataset.deviceTab));
    tab.addEventListener("keydown", (event) => {
        const index = deviceTabs.indexOf(tab);
        const next = {
            ArrowRight: (index + 1) % deviceTabs.length,
            ArrowLeft: (index + deviceTabs.length - 1) % deviceTabs.length,
            Home: 0,
            End: deviceTabs.length - 1
        }[event.key];
        if (next === undefined) return;
        event.preventDefault();
        if (selectDeviceTab(deviceTabs[next].dataset.deviceTab)) deviceTabs[next].focus();
    });
}

$("device-details-form").addEventListener("input", () => {
    state.deviceDirty = true;
    showMessage("device-details-error", "");
    updateDeviceEditControls();
});
$("device-details-form").addEventListener("submit", (event) => {
    event.preventDefault();
    const displayName = $("device-display-name").value.trim();
    if (!displayName) {
        showMessage("device-details-error", "Enter a controller name.", true);
        return;
    }
    saveDeviceEdit("details", { displayName, location: $("device-location").value.trim() || null });
});

$("device-connection-form").addEventListener("input", () => {
    state.deviceDirty = true;
    clearConnectionTest();
    updateDeviceEditControls();
});
$("device-connection-form").addEventListener("submit", (event) => {
    event.preventDefault();
    const body = connectionRequest();
    if (body.fixedIp === "") {
        showMessage("device-connection-feedback", "Enter a fixed IP address.", true);
        return;
    }
    clearConnectionTest();
    saveDeviceEdit("connection", body);
});
$("btn-test-connection").addEventListener("click", testDeviceConnection);

$("schedule-form").addEventListener("input", (event) => {
    showMessage("sched-error", "");
    const field = event.target;
    if (field.id === "sched-frequency") {
        updateScheduleForm();
        updateScheduleTiming();
    } else if (field.id === "sched-time" || field.id === "sched-end-time" || field.id === "sched-raise-limit" || durationFields.includes(field)) {
        updateScheduleTiming(field.id === "sched-end-time");
    }
});

$("schedule-form").addEventListener("submit", (event) => {
    event.preventDefault();
    const index = Number($("sched-edit-index").value);
    const draft = state.configDraft;
    const schedules = [...draft.schedules];
    const id = schedules[index]?.id ?? schedules.reduce((maximum, item) => Math.max(maximum, item.id), 0) + 1;
    const frequency = $("sched-frequency").value;
    const schedule = {
        id,
        startTime: $("sched-time").value.slice(0, 5),
        durationSeconds: getScheduleDuration(),
        enabled: schedules[index]?.enabled ?? true,
        frequency,
        daysOfWeek: frequency === "WEEKLY"
            ? [...$("sched-weekdays").querySelectorAll("input:checked")].map((day) => day.value) : [],
        date: frequency === "ONCE" ? $("sched-date").value : null
    };
    if (index < 0) schedules.push(schedule);
    else schedules[index] = schedule;
    const configuredLimit = draftLimitForSchedule(schedule.durationSeconds);
    const validationError = validateSchedules({ ...draft, schedules });
    if (validationError) {
        showMessage("sched-error", validationError, true);
        return;
    }
    draft.maxWateringDurationSeconds = configuredLimit;
    writeDuration(wateringLimitFields, configuredLimit);
    draft.schedules = schedules;
    markConfigDirty();
    closeModal();
    renderScheduleList();
    $("btn-add-schedule").focus();
});

async function saveConfig() {
    const draft = state.configDraft;
    if (!draft || state.configSaving) return;
    const settings = state.page === "devices";
    const errorId = configErrorId();
    if (!Number.isFinite(draft.maxWateringDurationSeconds) || draft.maxWateringDurationSeconds < 1
        || draft.maxWateringDurationSeconds > maxDurationSeconds) {
        showMessage(errorId, "Choose a maximum run time from 1 sec to 2 hr.", true);
        return;
    }
    if (!Number.isFinite(draft.heartbeatIntervalSeconds) || draft.heartbeatIntervalSeconds < 10
        || draft.heartbeatIntervalSeconds > 3600) {
        showMessage(errorId, "Choose a heartbeat interval from 10 sec to 1 hr.", true);
        return;
    }
    const validationError = validateSchedules(draft);
    if (validationError) {
        showMessage(errorId, validationError, true);
        return;
    }
    state.configSaving = true;
    updateSaveControls();
    try {
        const previousVersion = state.config?.configVersion;
        const config = await apiFetch("/api/v1/devices/" + encodeURIComponent(state.selectedDeviceId) + "/config", {
            method: "PUT",
            body: JSON.stringify(draft)
        });
        state.config = config;
        state.configDraft = null;
        state.configDirty = false;
        state.configSaving = false;
        renderConfigMeta();
        prepareConfigDraft();
        const saved = settings ? "Settings saved" : "Schedules saved";
        const syncStatus = config.configVersion !== previousVersion ? configLabels[config.syncStatus] : "";
        toast(config.syncError || [saved, syncStatus].filter(Boolean).join(" · "), config.syncStatus === "REJECTED");
        await refreshSelectedDevice().catch(() => {});
    } catch (error) {
        showMessage(errorId, error.message, true);
    } finally {
        state.configSaving = false;
        updateSaveControls();
    }
}

$("btn-save-config").addEventListener("click", saveConfig);
$("btn-save-settings").addEventListener("click", saveConfig);

$("btn-open-register").addEventListener("click", () => {
    if (!canLeavePage()) return;
    $("register-form").reset();
    $("btn-submit-register").disabled = false;
    showMessage("reg-error", "");
    $("reg-token-box").classList.add("hidden");
    $("reg-token-value").textContent = "";
    showModal("register-modal", "reg-device-id");
});

$("register-form").addEventListener("submit", async (event) => {
    event.preventDefault();
    const submit = $("btn-submit-register");
    if (submit.disabled) return;
    submit.disabled = true;
    showMessage("reg-error", "");
    try {
        const response = await apiFetch("/api/v1/devices", {
            method: "POST",
            body: JSON.stringify({
                deviceId: $("reg-device-id").value.trim(),
                displayName: $("reg-display-name").value.trim(),
                location: $("reg-location").value.trim() || null,
                timezone: $("reg-timezone").value.trim()
            })
        });
        $("reg-token-value").textContent = response.rawDeviceToken;
        $("reg-token-box").classList.remove("hidden");
        toast("Registered " + response.device.displayName);
        await loadDevices(response.device.deviceId).catch((error) => toast(error.message, true));
    } catch (error) {
        submit.disabled = false;
        showMessage("reg-error", error.message, true);
    }
});

async function initAuth() {
    try {
        const auth = await apiFetch("/api/v1/auth/me");
        if (auth.authenticated) await startApp();
        else showLoginView();
    } catch {
        showLoginView();
    }
}

initAuth();
