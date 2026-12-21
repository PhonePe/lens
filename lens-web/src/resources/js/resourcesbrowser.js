let _rbView = 'strings';
let _rbStrings = null, _rbColors = null, _rbDimens = null;
let _rbFilter = '';
let _rbError = '';

async function rbResponseJson(response) {
    let data;
    try {
        data = await response.json();
    } catch {
        data = null;
    }
    if (!response.ok) {
        throw new Error(data?.error || data?.message || `Request failed (${response.status})`);
    }
    if (!data || typeof data !== 'object' || Array.isArray(data)) {
        throw new Error('Invalid Resources API response');
    }
    return data;
}

async function rbLoad() {
    _rbError = '';
    rbRender();
    try {
        if (_rbView === 'strings' && !_rbStrings) {
            _rbStrings = await rbResponseJson(await fetch('/api/resources/strings'));
        } else if (_rbView === 'colors' && !_rbColors) {
            _rbColors = await rbResponseJson(await fetch('/api/resources/colors'));
        } else if (_rbView === 'dimens' && !_rbDimens) {
            _rbDimens = await rbResponseJson(await fetch('/api/resources/dimens'));
        }
    } catch (error) {
        _rbError = error.message || 'Could not load resources';
        rbToast('❌ ' + _rbError);
    }
    rbRender();
}

function rbSwitch(v) { _rbView = v; _rbFilter = ''; rbLoad(); }
function rbSetFilter(q) { _rbFilter = q.toLowerCase(); rbRender(); }
function rbDoFilter() {
    const val = document.getElementById('rbFilterInput').value;
    _rbFilter = val.toLowerCase();
    rbRender();
    // restore focus to input after re-render
    setTimeout(() => {
        const el = document.getElementById('rbFilterInput');
        if (el) { el.focus(); el.setSelectionRange(el.value.length, el.value.length); }
    }, 0);
}
function rbClearFilter() {
    _rbFilter = '';
    rbRender();
    setTimeout(() => {
        const el = document.getElementById('rbFilterInput');
        if (el) { el.focus(); }
    }, 0);
}

function rbEsc(s) { const d = document.createElement('div'); d.textContent = (s==null?'':s); return d.innerHTML; }

function rbRender() {
    const root = document.getElementById('rbRoot');
    let h = '';
    h += '<div class="rb-header"><h1>🎨 Resources</h1>';
    h += '<div style="display:flex;align-items:center;gap:10px;">';
    h += '<div class="rb-muted">Edits apply live & persist across restarts · read-only browse + override</div>';
    h += '<button class="rb-help-btn" onclick="rbToggleHelp(true)">❓ How it works</button>';
    h += '<button class="rb-help-btn" onclick="rbToggleInternals(true)">🔬 Internals</button>';
    h += '</div></div>';

    h += '<div class="rb-tabs">';
    h += rbTabBtn('strings', '🔤 Strings');
    h += rbTabBtn('colors', '🎨 Colors');
    h += rbTabBtn('dimens', '📏 Dimens');
    h += '</div>';

    h += '<div class="rb-toolbar">';
    h += '<button class="rb-btn" onclick="rbExport()">📤 Export overrides as XML</button>';
    h += '<button class="rb-btn" onclick="rbResetAll()">♻️ Reset all overrides</button>';
    h += '</div>';

    h += '<div style="display:flex;gap:8px;margin-bottom:8px;">';
    h += '<input class="rb-filter" id="rbFilterInput" placeholder="🔍 Filter by name or value…" onkeydown="if(event.key===\'Enter\')rbDoFilter()" value="' + rbEsc(_rbFilter) + '">';
    h += '<button class="rb-btn" onclick="rbDoFilter()" style="white-space:nowrap;">🔍 Search</button>';
    if (_rbFilter) h += '<button class="rb-btn" onclick="rbClearFilter()">✕ Clear</button>';
    h += '</div>';

    if (_rbError) h += rbErr(_rbError);
    else if (_rbView === 'strings') h += rbRenderStrings();
    else if (_rbView === 'colors') h += rbRenderColors();
    else if (_rbView === 'dimens') h += rbRenderDimens();

    root.innerHTML = h;
}

function rbTabBtn(id, label) {
    return '<button class="rb-tab' + (_rbView===id?' active':'') + '" onclick="rbSwitch(\'' + id + '\')">' + label + '</button>';
}

// ===== Strings =====
function rbRenderStrings() {
    if (!_rbStrings) return '<div class="rb-loading">Loading strings…</div>';
    if (!_rbStrings.success) return rbErr(_rbStrings.error);
    const realLocales = _rbStrings.realLocales || [];
    const totalBundled = _rbStrings.totalBundledLocales || 0;
    let items = _rbStrings.strings || [];
    if (_rbFilter) items = items.filter(s => s.name.toLowerCase().includes(_rbFilter) ||
        (s.default||'').toLowerCase().includes(_rbFilter) ||
        Object.values(s.translations||{}).some(v => (v||'').toLowerCase().includes(_rbFilter)));

    // Honest header: real app translations vs bundled library locales
    let h = '<div class="rb-muted" style="margin-bottom:8px;">' + items.length + ' strings · ';
    if (realLocales.length === 0) {
        h += '<span style="color:#FF9800;">no app translations</span> — every locale falls back to the default value (' + totalBundled + ' locales bundled by libraries)';
    } else {
        h += '<span style="color:#4CAF50;">' + realLocales.length + ' translated locale(s):</span> ' + realLocales.map(rbEsc).join(', ');
    }
    h += '</div>';

    for (const s of items.slice(0, 2000)) {
        const baseVal = s.overridden ? s.overrideValue : (s.default || '');
        const tCount = s.translatedCount || 0;
        h += '<div class="rb-row" style="align-items:flex-start;">';
        h += '<div class="rb-name">' + rbEsc(s.name) + (s.overridden?' <span class="rb-badge-ov">edited</span>':'') + '</div>';
        h += '<div class="rb-val">';
        h += '<div style="display:flex; gap:6px; align-items:center;">';
        h += '<input class="rb-edit" id="str_' + s.id + '" value="' + rbEsc(baseVal) + '">';
        h += '<button class="rb-btn" onclick="rbSaveString(' + s.id + ',\'' + rbEsc(s.resName) + '\',\'' + rbEsc(s.name) + '\')">💾</button>';
        if (s.overridden) h += '<button class="rb-btn" onclick="rbReset(\'' + rbEsc(s.resName) + '\')">↺</button>';
        h += '</div>';
        // Only show locales that have a REAL translation (different from default)
        if (tCount > 0) {
            h += '<div style="font-size:11px; color:#999; margin-top:4px;">';
            const tr = s.translations || {};
            for (const loc of Object.keys(tr)) {
                h += '<div style="padding:1px 0;"><span class="rb-locale-chip">' + rbEsc(loc) + '</span><span style="color:#aaa;">' + rbEsc(tr[loc]) + '</span></div>';
            }
            h += '</div>';
        } else {
            h += '<div class="rb-muted" style="margin-top:3px;">no translations — falls back to default</div>';
        }
        h += '</div></div>';
    }
    return h;
}

function rbSaveString(id, resName, name) {
    const val = document.getElementById('str_' + id).value;
    rbPostOverride(resName, 'STRING', name, val);
}

// ===== Colors =====
function rbRenderColors() {
    if (!_rbColors) return '<div class="rb-loading">Loading colors…</div>';
    if (!_rbColors.success) return rbErr(_rbColors.error);
    let items = _rbColors.colors || [];
    if (_rbFilter) items = items.filter(c => c.name.toLowerCase().includes(_rbFilter) ||
        (c.light||'').toLowerCase().includes(_rbFilter));

    let h = '<div class="rb-muted" style="margin-bottom:8px;">' + items.length + ' colors</div>';
    for (const c of items.slice(0, 2000)) {
        const cur = c.overridden ? c.overrideValue : (c.light || '#00000000');
        h += '<div class="rb-row">';
        h += '<div class="rb-swatch" style="background:' + rbHexCss(cur) + ';"></div>';
        h += '<div class="rb-name">' + rbEsc(c.name) + (c.overridden?' <span class="rb-badge-ov">edited</span>':'') + '</div>';
        h += '<div style="font-family:monospace; font-size:12px; color:#aaa; min-width:100px;">' + rbEsc(cur) + '</div>';
        if (c.hasDarkVariant) h += '<div style="display:flex; align-items:center; gap:4px;"><span class="rb-muted">dark</span><div class="rb-swatch" style="width:22px;height:22px;background:' + rbHexCss(c.dark) + ';"></div></div>';
        h += '<input type="color" value="' + rbHexCss6(cur) + '" id="col_' + c.id + '" style="width:36px;height:30px;background:none;border:none;cursor:pointer;">';
        h += '<input class="rb-edit" style="max-width:120px;" id="colhex_' + c.id + '" value="' + rbEsc(cur) + '">';
        h += '<button class="rb-btn" onclick="rbSaveColor(' + c.id + ',\'' + rbEsc(c.resName) + '\',\'' + rbEsc(c.name) + '\')">💾</button>';
        if (c.overridden) h += '<button class="rb-btn" onclick="rbReset(\'' + rbEsc(c.resName) + '\')">↺</button>';
        h += '</div>';
    }
    // keep picker and hex in sync
    setTimeout(() => {
        for (const c of items.slice(0,2000)) {
            const p = document.getElementById('col_'+c.id), x = document.getElementById('colhex_'+c.id);
            if (p && x) p.oninput = () => { x.value = p.value.toUpperCase(); };
        }
    }, 0);
    return h;
}

function rbSaveColor(id, resName, name) {
    const hex = document.getElementById('colhex_' + id).value.trim();
    rbPostOverride(resName, 'COLOR', name, hex);
}

// ===== Dimens =====
function rbRenderDimens() {
    if (!_rbDimens) return '<div class="rb-loading">Loading dimens…</div>';
    if (!_rbDimens.success) return rbErr(_rbDimens.error);
    let items = _rbDimens.dimens || [];
    if (!items.length) return '<p class="rb-muted">This app defines no dimension resources.</p>';
    if (_rbFilter) items = items.filter(d => d.name.toLowerCase().includes(_rbFilter));
    const density = _rbDimens.density || 1;

    let h = '<div class="rb-col-head"><div style="flex:1;">Name</div><div style="width:120px;">dp</div><div style="width:120px;">px</div><div style="width:160px;">Edit (px)</div></div>';
    for (const d of items.slice(0, 2000)) {
        const px = d.overridden ? parseFloat(d.overrideValue) : d.px;
        const dp = density>0 ? (px/density) : px;
        h += '<div class="rb-row">';
        h += '<div class="rb-name" style="flex:1;">' + rbEsc(d.name) + (d.overridden?' <span class="rb-badge-ov">edited</span>':'') + '</div>';
        h += '<div style="width:120px; font-family:monospace; color:#aaa;">' + dp.toFixed(1) + ' dp</div>';
        h += '<div style="width:120px; font-family:monospace; color:#aaa;">' + px.toFixed(1) + ' px</div>';
        h += '<div style="width:160px; display:flex; gap:4px;"><input class="rb-edit" id="dim_' + d.id + '" value="' + px.toFixed(1) + '">';
        h += '<button class="rb-btn" onclick="rbSaveDimen(' + d.id + ',\'' + rbEsc(d.resName) + '\',\'' + rbEsc(d.name) + '\')">💾</button>';
        if (d.overridden) h += '<button class="rb-btn" onclick="rbReset(\'' + rbEsc(d.resName) + '\')">↺</button>';
        h += '</div></div>';
    }
    return h;
}

function rbSaveDimen(id, resName, name) {
    const px = document.getElementById('dim_' + id).value.trim();
    rbPostOverride(resName, 'DIMEN', name, px);
}

// ===== Shared actions =====
async function rbPostOverride(resName, type, name, value) {
    try {
        const resp = await fetch('/api/resources/override', {
            method: 'POST', headers: {'Content-Type':'application/json'},
            body: JSON.stringify({ resName, type, name, value })
        });
        const data = await rbResponseJson(resp);
        if (!data.success) throw new Error(data.error || 'Override failed');
        rbToast('✅ Saved — screen refreshing on device');
        rbInvalidate();
    } catch (error) {
        rbToast('❌ ' + (error.message || 'Override failed'));
    }
}

async function rbReset(resName) {
    try {
        const response = await fetch('/api/resources/reset', { method:'POST', headers:{'Content-Type':'application/json'}, body: JSON.stringify({ resName }) });
        const data = await rbResponseJson(response);
        if (data.success === false) throw new Error(data.error || 'Could not remove override');
        rbToast('↺ Override removed');
        rbInvalidate();
    } catch (error) {
        rbToast('❌ ' + (error.message || 'Could not remove override'));
    }
}

async function rbResetAll() {
    if (!confirm('Remove ALL resource overrides?')) return;
    try {
        const response = await fetch('/api/resources/reset', { method:'POST', headers:{'Content-Type':'application/json'}, body: '{}' });
        const data = await rbResponseJson(response);
        if (data.success === false) throw new Error(data.error || 'Could not reset overrides');
        rbToast('♻️ All overrides cleared');
        rbInvalidate();
    } catch (error) {
        rbToast('❌ ' + (error.message || 'Could not reset overrides'));
    }
}

async function rbExport() {
    try {
        const data = await rbResponseJson(await fetch('/api/resources/export'));
        if (data.success === false || typeof data.xml !== 'string') {
            throw new Error(data.error || 'Invalid resource export response');
        }
        const blob = new Blob([data.xml], { type:'text/xml' });
        const a = document.createElement('a');
        a.href = URL.createObjectURL(blob);
        a.download = 'resource_overrides.xml';
        a.click();
        rbToast('📤 Exported ' + (data.count||0) + ' overrides');
    } catch (error) {
        rbToast('❌ ' + (error.message || 'Could not export overrides'));
    }
}

function rbInvalidate() { _rbStrings=null; _rbColors=null; _rbDimens=null; rbLoad(); }

function rbToast(msg) {
    let t = document.getElementById('rbToast');
    if (!t) { t = document.createElement('div'); t.id='rbToast';
        t.style.cssText='position:fixed;bottom:24px;left:50%;transform:translateX(-50%);background:#252525;border:1px solid #4CAF50;color:#fff;padding:10px 18px;border-radius:8px;z-index:9999;font-size:13px;';
        document.body.appendChild(t); }
    t.textContent = msg; t.style.opacity='1';
    clearTimeout(window._rbToastT);
    window._rbToastT = setTimeout(()=>{ t.style.opacity='0'; }, 2500);
}

function rbErr(e) { return '<div style="padding:20px;color:#f44336;">⚠️ ' + rbEsc(e||'Could not load resources. The app R class may be under a different package.') + '</div>'; }

function rbToggleHelp(show) {
    document.getElementById('rbHelpPanel').classList.toggle('active', show);
    document.getElementById('rbOverlay').classList.toggle('active', show);
    if (show) document.getElementById('rbInternalsPanel').classList.remove('active');
}
function rbToggleInternals(show) {
    document.getElementById('rbInternalsPanel').classList.toggle('active', show);
    document.getElementById('rbOverlay').classList.toggle('active', show);
    if (show) document.getElementById('rbHelpPanel').classList.remove('active');
}

function rbHexCss(h) {
    if (!h) return '#00000000';
    // #AARRGGBB -> rgba for CSS
    if (h.length === 9) {
        const a = parseInt(h.substr(1,2),16)/255, r=parseInt(h.substr(3,2),16), g=parseInt(h.substr(5,2),16), b=parseInt(h.substr(7,2),16);
        return 'rgba('+r+','+g+','+b+','+a.toFixed(2)+')';
    }
    return h;
}
function rbHexCss6(h) {
    if (!h) return '#000000';
    if (h.length === 9) return '#' + h.substr(3,6);
    if (h.length === 7) return h;
    return '#000000';
}

// Inject static help panel HTML content (moved from Kotlin template to keep .kt files clean)
function rbInitHelpPanels() {
    const helpPanel = document.getElementById('rbHelpPanel');
    if (helpPanel) {
        helpPanel.innerHTML = `
            <button class="rb-help-close" onclick="rbToggleHelp(false)">✕</button>
            <h3>❓ How Resources Browser Works</h3>
            <p>This tool lets you <b>browse and live-edit</b> your app's strings, colors, and dimensions <b>without restarting the app</b>.</p>
            <h4>🔧 The Flow</h4>
            <pre>Web UI ──▶ Lens HTTP Server ──▶ Override Store
                                    │
                      ┌─────────────┼─────────────┐
                      ▼             ▼              ▼
                 getString()    getColor()   getDimension()
                  (live)          (live)        (live)</pre>
            <h4>📝 Example: Changing a String</h4>
            <ol style="font-size:12px;color:#bbb;line-height:1.6;padding-left:16px;">
                <li>Find <code>app_title</code> in the Strings tab</li>
                <li>Type the new value in the edit box</li>
                <li>Click 💾 — the change is saved instantly</li>
                <li>The app screen <b>refreshes automatically</b> with the new text</li>
            </ol>
            <h4>💡 Key Points</h4>
            <ul style="font-size:12px;color:#bbb;line-height:1.6;padding-left:16px;">
                <li><b>Persistent:</b> Overrides survive app restarts (stored in SharedPreferences)</li>
                <li><b>Survive rebuilds:</b> Stored by resource <i>name</i>, not ID</li>
                <li><b>Export:</b> Use "Export overrides as XML" to get a ready-to-use strings.xml / colors.xml</li>
                <li><b>Reset:</b> Click ↺ on any row to revert, or "Reset all" to clear everything</li>
            </ul>`;
    }
    const internalsPanel = document.getElementById('rbInternalsPanel');
    if (internalsPanel) {
        internalsPanel.innerHTML = `
            <button class="rb-help-close" onclick="rbToggleInternals(false)">✕</button>
            <h3>🔬 How This Actually Works</h3>
            <p>Lens uses <b>reflection</b> to replace each Activity's <code>mResources</code> field with a
            <code>LensResources</code> wrapper. When your code calls <code>getString()</code>, it goes through
            the wrapper which checks for overrides first.</p>
            <h4>🔧 XML Layouts</h4>
            <p>A <code>LensInflaterFactory</code> hook patches views <i>after</i> inflation, applying overrides
            to <code>android:text</code>, <code>android:textColor</code>, <code>android:background</code>, etc.</p>
            <h4>🌳 Live Updates</h4>
            <p>When you save an override, Lens walks the entire live view tree and patches every matching view instantly.
            Compose screens get <code>Activity.recreate()</code> to refresh.</p>
            <h4>💾 Persistence</h4>
            <p>Overrides are stored by resource <b>name</b> (not numeric ID) so they survive rebuilds.
            Data is saved as JSON in SharedPreferences.</p>`;
    }
}

rbLoad();
rbInitHelpPanels();
