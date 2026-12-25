const secondsPerDay = 86_400;
const millisecondsPerDay = 86_400_000;
const monday = Date.UTC(2000, 0, 3) / millisecondsPerDay;
export const maxDurationSeconds = 2 * 60 * 60;
const weekdays = ["SUNDAY", "MONDAY", "TUESDAY", "WEDNESDAY", "THURSDAY", "FRIDAY", "SATURDAY"];
const dateFormat = new Intl.DateTimeFormat(undefined, {
    day: "numeric", month: "short", year: "numeric", timeZone: "UTC"
});

export function schedulePattern(schedule) {
    if (schedule.frequency === "WEEKLY") {
        return schedule.daysOfWeek.map((day) => day[0] + day.slice(1, 3).toLowerCase()).join(", ");
    }
    if (schedule.frequency === "ONCE") {
        return dateFormat.format(new Date(schedule.date + "T00:00:00Z"));
    }
    return "Every day";
}

export function timeParts(seconds) {
    return [Math.floor(seconds / 3600), Math.floor(seconds / 60) % 60, seconds % 60];
}

export function scheduleEndTime(startTime, durationSeconds) {
    const endSeconds = startSecond(startTime) + durationSeconds;
    return timeParts(endSeconds % secondsPerDay).map((part) => String(part).padStart(2, "0")).join(":");
}

export function durationBetweenTimes(startTime, endTime) {
    return (startSecond(endTime) - startSecond(startTime) + secondsPerDay) % secondsPerDay;
}

export function scheduleWindow(startTime, durationSeconds) {
    const end = scheduleEndTime(startTime, durationSeconds);
    const endTime = end.endsWith(":00") ? end.slice(0, 5) : end;
    const nextDay = startSecond(startTime) + durationSeconds >= secondsPerDay;
    return startTime + "–" + endTime + (nextDay ? " next day" : "");
}

export function durationLabel(totalSeconds) {
    const [hours, minutes, seconds] = timeParts(totalSeconds);
    return [hours && hours + " hr", minutes && minutes + " min", seconds && seconds + " sec"]
        .filter(Boolean).join(" ") || "0 sec";
}

export function isPlanOnly(schedule, configuredLimit) {
    return (schedule.frequency || "DAILY") !== "DAILY" || schedule.durationSeconds > configuredLimit;
}

export function validateSchedules(draft) {
    const enabledWindows = [];
    for (const schedule of draft.schedules) {
        if (!Number.isInteger(schedule.durationSeconds) || schedule.durationSeconds < 1
                || schedule.durationSeconds > maxDurationSeconds) {
            return "Choose a duration from 1 second to " + durationLabel(maxDurationSeconds) + ".";
        }
        if (schedule.frequency === "WEEKLY" && !schedule.daysOfWeek.length) {
            return "Select at least one day of the week.";
        }
        if (schedule.frequency === "ONCE" && !schedule.date) {
            return "Select a date for this schedule.";
        }
        if (!schedule.enabled) continue;

        const current = toWindow(schedule);
        for (const earlier of enabledWindows) {
            if (overlaps(current, earlier)) {
                return describe(current.schedule) + " overlaps " + describe(earlier.schedule) + ".";
            }
        }
        enabledWindows.push(current);
    }
    return null;
}

function describe(schedule) {
    return schedulePattern(schedule) + " " + scheduleWindow(schedule.startTime, schedule.durationSeconds);
}

function startSecond(startTime) {
    const [hour, minute, second = 0] = startTime.split(":").map(Number);
    return hour * 3600 + minute * 60 + second;
}

function toWindow(schedule) {
    const day = schedule.date ? Date.parse(schedule.date + "T00:00:00Z") / millisecondsPerDay : null;
    const start = startSecond(schedule.startTime);
    return { schedule, day, start, end: start + schedule.durationSeconds };
}

function occursOn(window, day) {
    if (window.day !== null) return window.day === day;
    const weekday = weekdays[new Date(day * millisecondsPerDay).getUTCDay()];
    return (window.schedule.frequency || "DAILY") === "DAILY" || window.schedule.daysOfWeek.includes(weekday);
}

function overlaps(left, right) {
    if (left.day !== null) return overlapsOn(left, right, left.day);
    if (right.day !== null) return overlapsOn(right, left, right.day);
    for (let day = monday; day < monday + 7; day++) {
        if (occursOn(left, day) && overlapsOn(left, right, day)) return true;
    }
    return false;
}

function overlapsOn(left, right, day) {
    for (let offset = -1; offset <= 1; offset++) {
        const shift = offset * secondsPerDay;
        if (occursOn(right, day + offset) && left.start < right.end + shift && right.start + shift < left.end) return true;
    }
    return false;
}
