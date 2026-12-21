// Stress Lab — renders /api/stresslab/state and wires actions.
(function () {
    'use strict';

    const POLL_MS = 1500;
    const openRows = new Set();
    let lastState = null;
    let awaitingRestart = false;
    let connected = null;

    // ---------- data ----------

    async function refresh() {
        try {
            const res = await fetch('/api/stresslab/state', { cache: 'no-store' });
            if (!res.ok) throw new Error('HTTP ' + res.status);
            const state = await res.json();
            if (awaitingRestart && lastState && state.process.pid !== lastState.process.pid) awaitingRestart = false;
            lastState = state;
            setConnection(true, state.process);
            render(state);
        } catch (e) {
            setConnection(false);
            if (awaitingRestart) renderResult(null);
        }
    }

    function render(state) {
        const tasks = state.tasks || [];
        setText('slStatActivities', state.activityCount);
        setText('slStatTasks', tasks.length);
        setText('slStatHeap', formatBytes(state.process.heapUsedBytes));
        setText('slStatUptime', formatDuration(state.process.uptimeMs));
        renderHeap(state.process);
        renderResult(state.processDeath);
        renderStack(tasks);
        renderTimeline(state.timeline || []);
    }

    // ---------- connection ----------

    function setConnection(live, process) {
        const el = document.getElementById('slConnection');
        if (!el) return;
        if (live) {
            el.className = 'sl-conn live';
            el.textContent = '● Live · PID ' + process.pid;
        } else {
            el.className = 'sl-conn dead';
            el.textContent = '● App process not running';
        }
        if (connected !== live) {
            connected = live;
            document.querySelectorAll('.sl-side .sl-btn, .sl-chip, .sl-row-actions .sl-btn')
                .forEach(b => { b.disabled = !live; });
        }
    }

    // ---------- process death result ----------

    function renderResult(result) {
        const el = document.getElementById('slProcessDeathResult');
        if (!el) return;
        if (awaitingRestart) {
            el.innerHTML = resultCard('waiting', '⏳', 'Waiting for the app to be reopened',
                'The process was killed after Android saved its state. Open the app again (from Recents or the launcher) — this page reconnects automatically and checks the restored screen.', false);
            return;
        }
        if (!result) { el.innerHTML = ''; return; }
        const stack = (result.previousStack || []).join(' → ') || '—';
        const killed = new Date(result.killedAt).toLocaleTimeString();
        const pids = '<code>' + result.previousPid + ' → ' + result.pid + '</code>';
        const resumed = '<code>' + escapeHtml(shortName(result.resumed)) + '</code>';
        let card;
        if (result.verdict === 'restored') {
            card = resultCard('restored', '✅', 'State restored after process death',
                resumed + ' was recreated from its saved state in a new process (' + pids + '). Check that the screen shows the same data, scroll position and inputs as before. Stack before kill: ' + escapeHtml(stack) + '.', true);
        } else if (result.verdict === 'partial') {
            card = resultCard('partial', '⚠️', 'Restored a different screen',
                'Expected <code>' + escapeHtml(shortName(result.expectedTop)) + '</code> on top but ' + resumed + ' resumed (with saved state). Stack before kill: ' + escapeHtml(stack) + '.', true);
        } else {
            card = resultCard('cold', '❌', 'App started fresh — nothing was restored',
                resumed + ' was created without saved state (' + pids + '). This happens if the app was launched with a new task, the launcher activity clears the task, or the system discarded the task. Killed at ' + killed + '.', true);
        }
        el.innerHTML = card;
    }

    function resultCard(kind, icon, title, body, dismissible) {
        return '<div class="sl-result ' + kind + '"><div class="icon">' + icon + '</div><div class="body"><h4>' + title +
            '</h4><p>' + body + '</p></div>' +
            (dismissible ? '<button class="sl-btn small ghost" data-action="dismiss-result">Dismiss</button>' : '') + '</div>';
    }

    // ---------- heap ----------

    function renderHeap(process) {
        const pct = process.heapMaxBytes ? Math.round(process.heapUsedBytes * 100 / process.heapMaxBytes) : 0;
        const bar = document.getElementById('slHeapBar');
        if (bar) {
            bar.style.width = pct + '%';
            bar.className = 'sl-heap-bar' + (pct > 85 ? ' danger' : pct > 65 ? ' warn' : '');
        }
        setText('slHeapLabel', formatBytes(process.heapUsedBytes) + ' of ' + formatBytes(process.heapMaxBytes) + ' heap (' + pct + '%)');
    }

    // ---------- back stack ----------

    function renderStack(tasks) {
        const el = document.getElementById('slStack');
        if (!el) return;
        if (!tasks.length) {
            el.innerHTML = '<div class="sl-empty">No activities alive. Open the app to see its back stack.</div>';
            return;
        }
        el.innerHTML = tasks.map(task => {
            const rows = task.activities.map((a, i) => renderActivity(a, i, task.activities.length)).join('');
            return '<div class="sl-task"><div class="sl-task-head">Task #' + task.taskId + ' · ' +
                task.activities.length + ' activit' + (task.activities.length === 1 ? 'y' : 'ies') + '</div>' + rows + '</div>';
        }).join('');
    }

    function renderActivity(a, index, count) {
        const state = (a.state || '').toLowerCase();
        const badges = ['<span class="sl-pill ' + state + '">' + escapeHtml(a.state) + '</span>'];
        if (a.restored) badges.push('<span class="sl-pill restored" title="Created from savedInstanceState">restored</span>');
        if (a.savedState) {
            const kind = sizeKind(a.savedState.bytes);
            badges.push('<span class="sl-pill size-' + kind + '" title="Size of the last onSaveInstanceState bundle">💾 ' + formatBytes(a.savedState.bytes) + '</span>');
        }
        const actions = [];
        if (index > 0) actions.push(actionBtn('pop-to', a, 'Pop to here', 'Finish every activity above ' + a.name));
        actions.push(actionBtn('recreate', a, 'Recreate', 'Recreate like a configuration change (ViewModels survive)'));
        actions.push(actionBtn('finish', a, 'Finish', 'Call finish() on ' + a.name, true));

        const open = openRows.has(String(a.id)) ? ' open' : '';
        return '<div class="sl-row' + (a.isTop ? ' top' : '') + open + '" data-row="' + a.id + '">' +
            '<div class="sl-row-main">' +
            '<span class="sl-pos">' + (index + 1) + '</span>' +
            '<div class="sl-name"><strong>' + escapeHtml(a.name) + '</strong>' +
            (a.isTop ? ' <span class="sl-hint">top</span>' : '') + (index === count - 1 && a.isTaskRoot ? ' <span class="sl-hint">root</span>' : '') +
            '<span class="pkg">' + escapeHtml(a.fullName) + '</span></div>' +
            '<div class="sl-badges">' + badges.join('') + '</div>' +
            '<div class="sl-row-actions">' + actions.join('') + '</div>' +
            '</div>' +
            '<div class="sl-row-details">' + renderDetails(a) + '</div>' +
            '</div>';
    }

    function actionBtn(action, a, label, title, danger) {
        return '<button class="sl-btn small ghost' + (danger ? ' danger' : '') + '" data-action="' + action +
            '" data-id="' + a.id + '" data-name="' + escapeAttr(a.name) + '" title="' + escapeAttr(title) + '">' + label + '</button>';
    }

    function renderDetails(a) {
        const created = 'Created ' + new Date(a.createdAt).toLocaleTimeString() + (a.restored ? ' from saved state' : ' fresh');
        if (!a.savedState) {
            return '<table class="sl-kv"><tr><td class="hint">' + created +
                '. Saved state is measured when Android calls onSaveInstanceState — send the app to the background or run “Simulate process death”.</td></tr></table>';
        }
        const s = a.savedState;
        let rows = '<tr><td class="hint" colspan="2">' + created + ' · last saved ' + new Date(s.at).toLocaleTimeString() + ' · ' +
            s.keyCount + ' keys · ' + sizeAdvice(s.bytes) + '</td></tr>';
        (s.entries || []).forEach(entry => {
            rows += '<tr><td class="k" title="' + escapeAttr(entry.key) + '">' + escapeHtml(keyLabel(entry.key)) + '</td><td class="b">' + formatBytes(entry.bytes) + '</td></tr>';
            (entry.children || []).forEach(child => {
                rows += '<tr><td class="k child" title="' + escapeAttr(child.key) + '">↳ ' + escapeHtml(keyLabel(child.key)) + '</td><td class="b">' + formatBytes(child.bytes) + '</td></tr>';
            });
        });
        return '<table class="sl-kv">' + rows + '</table>';
    }

    const KEY_LABELS = {
        'android:viewHierarchyState': 'View hierarchy (inputs, scroll, focus)',
        'androidx.lifecycle.BundlableSavedStateRegistry.key': 'SavedStateRegistry',
        'android:support:fragments': 'Fragments',
        'android:fragments': 'Fragments',
        'android:support:activity-result': 'Activity result registry',
        'androidx.lifecycle.internal.SavedStateHandlesProvider': 'SavedStateHandle (ViewModels)',
        'android:savedDialogs': 'Managed dialogs',
        'android:support:lifecycle': 'Lifecycle'
    };

    function keyLabel(key) {
        if (KEY_LABELS[key]) return KEY_LABELS[key] + '  ·  ' + key;
        if (key.indexOf('SaveableStateRegistry') >= 0) return 'rememberSaveable (Compose)  ·  ' + key;
        return key;
    }

    function sizeKind(bytes) {
        if (bytes > 500 * 1024) return 'danger';
        if (bytes > 100 * 1024) return 'warn';
        return 'ok';
    }

    function sizeAdvice(bytes) {
        const kind = sizeKind(bytes);
        if (kind === 'danger') return '⚠️ close to the ~1 MB Binder limit (TransactionTooLargeException risk)';
        if (kind === 'warn') return 'large — keep saved state small (IDs, not data)';
        return 'healthy size';
    }

    // ---------- timeline ----------

    function renderTimeline(items) {
        const el = document.getElementById('slTimeline');
        if (!el) return;
        if (!items.length) { el.innerHTML = '<div class="sl-empty">No events yet.</div>'; return; }
        el.innerHTML = items.map(item =>
            '<div class="sl-tl ' + escapeAttr(item.kind) + '"><span class="t">' + new Date(item.at).toLocaleTimeString() +
            '</span><span class="s" title="' + escapeAttr(item.source) + '">' + escapeHtml(item.source) +
            '</span><span class="e">' + escapeHtml(item.event) + '</span><span class="d">' + escapeHtml(item.detail || '') + '</span></div>'
        ).join('');
    }

    // ---------- actions ----------

    document.addEventListener('click', async (event) => {
        const target = event.target.closest('button, .sl-row-main');
        if (!target) return;

        if (target.classList.contains('sl-row-main')) {
            const row = target.closest('.sl-row');
            const id = row.dataset.row;
            row.classList.toggle('open');
            if (row.classList.contains('open')) openRows.add(id); else openRows.delete(id);
            return;
        }
        event.stopPropagation();

        const action = target.dataset.action;
        if (action === 'finish' || action === 'recreate' || action === 'pop-to') {
            if (action === 'finish' && !confirm('Finish ' + target.dataset.name + '?')) return;
            if (action === 'pop-to' && !confirm('Finish every activity above ' + target.dataset.name + '?')) return;
            await post('/api/stresslab/activity/' + action, { id: Number(target.dataset.id) });
            return;
        }
        if (action === 'dismiss-result') {
            await post('/api/stresslab/process/dismiss', {}, true);
            return;
        }
        if (target.id === 'slProcessDeath') {
            if (!confirm('Send the app to the background and kill its process once state is saved?')) return;
            const result = await post('/api/stresslab/process/death');
            if (result.success) { awaitingRestart = true; renderResult(null); }
            return;
        }
        if (target.id === 'slKillNow') {
            if (!confirm('Kill the process immediately? The foreground screen will not save its state.')) return;
            await post('/api/stresslab/process/kill');
            return;
        }
        if (target.dataset.trim) {
            await post('/api/stresslab/memory/trim', { level: target.dataset.trim });
            return;
        }
        if (target.dataset.crash) {
            if (!confirm('Crash the app on the ' + target.dataset.crash + ' thread?')) return;
            await post('/api/stresslab/crash', { thread: target.dataset.crash });
            return;
        }
        if (target.id === 'slAnr') {
            const seconds = parseInt(document.getElementById('slAnrSeconds').value, 10) || 6;
            if (!confirm('Block the main thread for ' + seconds + 's?')) return;
            await post('/api/stresslab/anr', { seconds });
            return;
        }
        if (target.id === 'slClearTimeline') {
            await post('/api/stresslab/timeline/clear', {}, true);
        }
    });

    async function post(url, body, silent) {
        let result;
        try {
            const res = await fetch(url, {
                method: 'POST',
                headers: { 'Content-Type': 'application/json' },
                body: JSON.stringify(body || {})
            });
            if (!res.ok) throw new Error('HTTP ' + res.status);
            result = await res.json();
        } catch (e) {
            result = { success: false, message: e.message };
        }
        if (!silent || !result.success) toast(result.message || (result.success ? 'Done' : 'Failed'), !result.success);
        setTimeout(refresh, 250);
        return result;
    }

    // ---------- utils ----------

    function toast(message, isError) {
        const container = document.getElementById('slToasts');
        if (!container) return;
        const el = document.createElement('div');
        el.className = 'sl-toast' + (isError ? ' error' : '');
        el.textContent = message;
        container.appendChild(el);
        setTimeout(() => { el.style.opacity = '0'; setTimeout(() => el.remove(), 300); }, 4000);
    }

    function setText(id, value) {
        const el = document.getElementById(id);
        if (el) el.textContent = value == null ? '—' : value;
    }

    function shortName(name) {
        if (!name) return '—';
        const i = name.lastIndexOf('.');
        return i >= 0 ? name.substring(i + 1) : name;
    }

    function formatBytes(bytes) {
        if (bytes == null || bytes < 0) return '—';
        if (bytes < 1024) return bytes + ' B';
        if (bytes < 1024 * 1024) return (bytes / 1024).toFixed(1) + ' KB';
        return (bytes / (1024 * 1024)).toFixed(1) + ' MB';
    }

    function formatDuration(ms) {
        const s = Math.floor((ms || 0) / 1000);
        if (s < 60) return s + 's';
        const m = Math.floor(s / 60);
        if (m < 60) return m + 'm ' + (s % 60) + 's';
        return Math.floor(m / 60) + 'h ' + (m % 60) + 'm';
    }

    function escapeHtml(value) {
        return String(value == null ? '' : value)
            .replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;');
    }

    function escapeAttr(value) {
        return escapeHtml(value).replace(/"/g, '&quot;').replace(/'/g, '&#39;');
    }

    refresh();
    setInterval(refresh, POLL_MS);
})();
