let databases = [];
let tables = [];
let currentDbName = "";
let currentTableName = "";
let currentTableData = null;
let rowRangeStart = 1;
let rowRangeEnd = 250;
let showAllRows = false;
let totalRowCount = 0;
let tableSearchText = "";
let sortColumn = null;
let sortDirection = "asc";

// ==================== BATCH EXECUTOR STATE ====================

let batchExecutorState = "idle"; // idle, validating, executing, success, partial_error, complete_error
let currentBatchResult = null;

async function databaseFetch(input, init) {
    const response = await fetch(input, init);
    let envelope;
    try {
        envelope = await response.json();
    } catch (_) {
        throw new Error("Invalid database API response (HTTP " + response.status + ")");
    }
    if (!response.ok && (!envelope || envelope.success !== false)) {
        throw new Error(envelope && (envelope.message || envelope.error) || "HTTP " + response.status);
    }
    if (!envelope || typeof envelope.success !== 'boolean' || !Object.prototype.hasOwnProperty.call(envelope, 'data') && envelope.success) {
        throw new Error('Invalid database API response');
    }
    const body = envelope.success
        ? envelope.data
        : { success: false, error: envelope.message || 'Database operation failed', errorCode: envelope.errorCode };
    return new Response(JSON.stringify(body), {
        status: response.status,
        statusText: response.statusText,
        headers: { 'Content-Type': 'application/json' }
    });
}

// ==================== Initialization ====================

document.addEventListener('DOMContentLoaded', () => {
    console.log("🚀 Batch Executor v2.0 - Loaded at " + new Date().toISOString());
    loadDatabases();
    loadRecentChanges();
    setupDragAndDrop();
});

// ==================== Database Operations ====================

async function loadDatabases() {
    console.log("Loading databases...");

    try {
        const response = await databaseFetch("/api/database/list");
        console.log("Database list response status:", response.status);

        if (!response.ok) {
            throw new Error("HTTP error: " + response.status);
        }

        databases = await response.json();
        console.log("Databases loaded:", databases.length, databases);

        document.getElementById("totalDatabases").textContent = databases.length;

        const dbSelect = document.getElementById("databaseSelect");
        dbSelect.innerHTML = "<option value=\"\">Select database...</option>";

        databases.forEach(db => {
            const option = document.createElement("option");
            option.value = db.name;
            option.textContent = db.name + " (" + formatBytes(db.size) + ")";
            dbSelect.appendChild(option);
        });

        if (databases.length === 0) {
            document.getElementById("tablesList").innerHTML = "<div style=\"text-align: center; color: #666; padding: 30px;\">No databases found</div>";
        }
    } catch (error) {
        console.error("Error loading databases:", error);
        showToast("Failed to load databases: " + error.message, "error");
    }
}

// ==================== Recent Changes Operations ====================

let recentChanges = [];

async function loadRecentChanges() {
    try {
        const response = await databaseFetch("/api/database/recent-changes");
        if (response.ok) {
            recentChanges = await response.json();
            renderRecentChanges();
        }
    } catch (error) {
        console.error("Error loading recent changes:", error);
    }
}

function renderRecentChanges() {
    const container = document.getElementById("recentChangesList");
    if (!container) return;

    if (recentChanges.length === 0) {
        container.innerHTML = '<div style="padding: 15px; text-align: center; color: #666; font-size: 12px;">✨ No changes yet<br><small>Edits & deletions will appear here</small></div>';
        return;
    }

    const html = recentChanges.slice(0, 20).map((change, index) => {
        const timeAgo = getTimeAgo(change.timestamp);
        const typeIcon = change.changeType === 'update' ? '✏️' : change.changeType === 'delete' ? '🗑️' : '➕';
        const typeColor = change.changeType === 'update' ? '#2196F3' : change.changeType === 'delete' ? '#f44336' : '#4CAF50';

        // Compact inline preview: key:value · key:value +N
        let previewHtml = '';
        if (change.details && typeof change.details === 'object') {
            const entries = Object.entries(change.details).slice(0, 2);
            previewHtml = entries.map(([key, value]) => {
                const displayValue = value === null ? 'NULL' : 
                    (String(value).length > 12 ? String(value).substring(0, 12) + '..' : String(value));
                return '<span style="color:#4CAF50;">' + escapeHtml(key) + '</span>:<span style="color:#aaa;">' + escapeHtml(displayValue) + '</span>';
            }).join(' · ');
            if (Object.keys(change.details).length > 2) {
                previewHtml += ' <span style="color:#555;">+' + (Object.keys(change.details).length - 2) + '</span>';
            }
        }

        return '<div class="rc-item" data-idx="' + index + '" style="padding:8px;margin-bottom:6px;background:#1a1a1a;border-radius:6px;border-left:3px solid ' + typeColor + ';font-size:11px;cursor:pointer;transition:background 0.15s;">' +
            '<div style="display:flex;justify-content:space-between;margin-bottom:3px;">' +
                '<span style="color:' + typeColor + ';font-weight:600;">' + typeIcon + ' ' + change.changeType.toUpperCase() + '</span>' +
                '<span style="color:#666;font-size:10px;">' + timeAgo + '<span class="arr" style="opacity:0;transition:opacity 0.15s;margin-left:4px;">→</span></span>' +
            '</div>' +
            '<div style="color:#FF9800;font-weight:500;">' + escapeHtml(change.tableName) + '</div>' +
            '<div style="color:#666;font-size:9px;">' + escapeHtml(change.databaseName) + '</div>' +
            (previewHtml ? '<div style="font-size:9px;margin-top:3px;overflow:hidden;text-overflow:ellipsis;white-space:nowrap;">' + previewHtml + '</div>' : '') +
        '</div>';
    }).join('');

    container.innerHTML = html;

    // Hover effects
    container.querySelectorAll('.rc-item').forEach(item => {
        item.onmouseenter = function() { this.style.background='#252525'; this.querySelector('.arr').style.opacity='1'; };
        item.onmouseleave = function() { this.style.background='#1a1a1a'; this.querySelector('.arr').style.opacity='0'; };
        item.onclick = function() { showChangeDetails(parseInt(this.dataset.idx)); };
    });
}

function showChangeDetails(index) {
    const change = recentChanges[index];
    if (!change) return;

    const typeIcon = change.changeType === 'update' ? '✏️' : change.changeType === 'delete' ? '🗑️' : '➕';
    const typeColor = change.changeType === 'update' ? '#2196F3' : change.changeType === 'delete' ? '#f44336' : '#4CAF50';
    const typeBg = change.changeType === 'update' ? 'rgba(33,150,243,0.1)' : change.changeType === 'delete' ? 'rgba(244,67,54,0.1)' : 'rgba(76,175,80,0.1)';
    const formattedTime = new Date(change.timestamp).toLocaleString();
    const prefix = change.changeType === 'update' ? '~' : change.changeType === 'delete' ? '-' : '+';

    let diffHtml = '<div style="color:#666;text-align:center;padding:20px;">No data available</div>';

    if (change.changeType === 'update' && change.details && change.oldValues) {
        // For UPDATES: Show only changed fields with old → new values
        const entries = Object.entries(change.details);
        const changedCount = entries.length;

        if (changedCount === 0) {
            diffHtml = '<div style="color:#666;text-align:center;padding:20px;">No fields were changed</div>';
        } else {
            diffHtml = '<div style="background:#0d0d0d;border-radius:8px;overflow:hidden;font-family:monospace;font-size:12px;">' +
                '<div style="padding:8px 12px;background:#1a1a1a;border-bottom:1px solid #333;color:#888;font-size:11px;">📄 ' + escapeHtml(change.tableName) + ' — ' + changedCount + ' field(s) changed</div>' +
                '<div style="max-height:280px;overflow-y:auto;">' +
                entries.map(([key, newValue]) => {
                    const oldValue = change.oldValues[key];
                    const oldDisplay = oldValue === null || oldValue === undefined ? '<span style="color:#888;font-style:italic;">NULL</span>' : '<span style="color:#f44336;">' + escapeHtml(String(oldValue)) + '</span>';
                    const newDisplay = newValue === null || newValue === undefined ? '<span style="color:#888;font-style:italic;">NULL</span>' : '<span style="color:#4CAF50;">' + escapeHtml(String(newValue)) + '</span>';
                    return '<div style="display:flex;border-bottom:1px solid #1a1a1a;background:' + typeBg + ';">' +
                        '<div style="width:24px;padding:8px 6px;text-align:center;color:' + typeColor + ';font-weight:bold;border-right:1px solid #1a1a1a;">' + prefix + '</div>' +
                        '<div style="flex:1;padding:8px;">' +
                            '<div style="color:#4CAF50;font-weight:600;font-size:11px;margin-bottom:4px;">' + escapeHtml(key) + '</div>' +
                            '<div style="display:flex;align-items:center;gap:8px;font-size:11px;">' +
                                '<span style="background:#2a1a1a;padding:2px 6px;border-radius:3px;border:1px solid #f4433633;">' + oldDisplay + '</span>' +
                                '<span style="color:#888;">→</span>' +
                                '<span style="background:#1a2a1a;padding:2px 6px;border-radius:3px;border:1px solid #4CAF5033;">' + newDisplay + '</span>' +
                            '</div>' +
                        '</div></div>';
                }).join('') + '</div></div>';
        }
    } else if (change.details && typeof change.details === 'object') {
        // For INSERT/DELETE: Show all fields
        const entries = Object.entries(change.details);
        const label = change.changeType === 'delete' ? 'deleted' : 'inserted';
        diffHtml = '<div style="background:#0d0d0d;border-radius:8px;overflow:hidden;font-family:monospace;font-size:12px;">' +
            '<div style="padding:8px 12px;background:#1a1a1a;border-bottom:1px solid #333;color:#888;font-size:11px;">📄 ' + escapeHtml(change.tableName) + ' — ' + entries.length + ' field(s) ' + label + '</div>' +
            '<div style="max-height:280px;overflow-y:auto;">' +
            entries.map(([key, value]) => {
                const val = value === null || value === undefined ? '<span style="color:#666;font-style:italic;">NULL</span>' : escapeHtml(String(value));
                return '<div style="display:flex;border-bottom:1px solid #1a1a1a;background:' + typeBg + ';">' +
                    '<div style="width:24px;padding:6px;text-align:center;color:' + typeColor + ';font-weight:bold;border-right:1px solid #1a1a1a;">' + prefix + '</div>' +
                    '<div style="flex:1;padding:6px 8px;display:flex;gap:6px;align-items:flex-start;">' +
                        '<span style="color:#4CAF50;font-weight:500;min-width:70px;font-size:11px;">' + escapeHtml(key) + '</span>' +
                        '<span style="color:#444;">:</span>' +
                        '<span style="color:#e0e0e0;flex:1;word-break:break-all;font-size:11px;">' + val + '</span>' +
                    '</div></div>';
            }).join('') + '</div></div>';
    }

    const content = '<div style="margin-bottom:12px;">' +
        '<div style="display:flex;align-items:center;gap:10px;padding:10px;background:' + typeBg + ';border-radius:8px;border:1px solid ' + typeColor + '22;">' +
            '<span style="font-size:24px;">' + typeIcon + '</span>' +
            '<div style="flex:1;"><div style="color:' + typeColor + ';font-weight:600;font-size:14px;">' + change.changeType.toUpperCase() + '</div>' +
                '<div style="color:#666;font-size:11px;">' + formattedTime + '</div></div>' +
            '<div style="text-align:right;"><div style="color:#FF9800;font-weight:500;">' + escapeHtml(change.tableName) + '</div>' +
                '<div style="color:#555;font-size:10px;">' + escapeHtml(change.databaseName) + '</div></div>' +
        '</div></div>' + diffHtml;

    showModal('📋 Diff View', content, [{ text: 'Close', class: 'primary', onclick: 'closeModal()' }]);
}

function getTimeAgo(timestamp) {
    const now = Date.now();
    const diff = now - timestamp;

    if (diff < 60000) return 'Just now';
    if (diff < 3600000) return Math.floor(diff / 60000) + 'm ago';
    if (diff < 86400000) return Math.floor(diff / 3600000) + 'h ago';
    return Math.floor(diff / 86400000) + 'd ago';
}

async function clearRecentChanges() {
    if (!confirm("Clear all recent changes history?")) return;

    try {
        const response = await databaseFetch("/api/database/recent-changes/clear", { method: "POST" });
        if (response.ok) {
            recentChanges = [];
            renderRecentChanges();
            showToast("History cleared", "success");
        } else {
            showToast("Failed to clear history", "error");
        }
    } catch (error) {
        console.error("Error clearing recent changes:", error);
        showToast("Error clearing history", "error");
    }
}

async function onDatabaseSelected() {
    const dbSelect = document.getElementById("databaseSelect");
    currentDbName = dbSelect.value;
    console.log("Database selected:", currentDbName);

    currentTableName = "";
    currentTableData = null;

    document.getElementById("currentTableDisplay").textContent = "None";

    if (!currentDbName) {
        document.getElementById("tablesList").innerHTML = "<div style=\"text-align: center; color: #666; padding: 30px;\">Select a database</div>";
        document.getElementById("totalTables").textContent = "0";
        showEmptyDataView();
        return;
    }

    await loadTables();
}

// ==================== Table Operations ====================

async function loadTables() {
    document.getElementById("tablesList").innerHTML = "<div style=\"text-align: center; color: #888; padding: 30px;\">Loading...</div>";

    try {
        console.log("Loading tables for:", currentDbName);
        const response = await databaseFetch("/api/database/tables?dbName=" + encodeURIComponent(currentDbName));
        console.log("Response status:", response.status);

        const text = await response.text();
        console.log("Response text:", text.substring(0, 500));

        let data;
        try {
            data = JSON.parse(text);
        } catch (parseError) {
            console.error("JSON parse error:", parseError);
            throw new Error("Invalid JSON response");
        }

        // Check if it's an error response
        if (data.error) {
            throw new Error(data.error);
        }

        // Check if it's an array (expected response)
        if (!Array.isArray(data)) {
            console.error("Unexpected response format:", data);
            throw new Error("Unexpected response format");
        }

        tables = data;
        console.log("Tables loaded:", tables.length);
        document.getElementById("totalTables").textContent = tables.length;

        renderTablesList();
        showEmptyDataView();
    } catch (error) {
        console.error("Error loading tables:", error);
        document.getElementById("tablesList").innerHTML = "<div style=\"text-align: center; color: #f44336; padding: 30px;\">Error: " + escapeHtml(error.message) + "</div>";
        document.getElementById("totalTables").textContent = "0";
    }
}

function renderTablesList(filter = "") {
    const container = document.getElementById("tablesList");
    const filteredTables = filter 
        ? tables.filter(t => t.name.toLowerCase().includes(filter.toLowerCase()))
        : tables;

    if (filteredTables.length === 0) {
        container.innerHTML = "<div style=\"text-align: center; color: #666; padding: 30px;\">" + 
            (filter ? "No tables match filter" : "No tables in database") + "</div>";
        return;
    }

    container.innerHTML = filteredTables.map((table, index) => {
        const isActive = table.name === currentTableName;
        return "<div class=\"table-item " + (isActive ? "active" : "") + "\" data-table-index=\"" + index + "\">" +
            "<span class=\"icon\">📊</span>" +
            "<span class=\"name\" title=\"" + escapeHtml(table.name) + "\">" + escapeHtml(table.name) + "</span>" +
        "</div>";
    }).join("");

    // Add click handlers
    container.querySelectorAll(".table-item").forEach(item => {
        item.addEventListener("click", function() {
            const index = parseInt(this.dataset.tableIndex);
            const table = filteredTables[index];
            if (table) {
                selectTable(table.name);
            }
        });
    });
}

function filterTables() {
    const filter = document.getElementById("tableSearch").value;
    renderTablesList(filter);
}

async function selectTable(tableName) {
    console.log("Selecting table:", tableName);
    currentTableName = tableName;
    rowRangeStart = 1;
    rowRangeEnd = 250;
    showAllRows = false;
    tableSearchText = "";
    sortColumn = null;
    sortDirection = "asc";
    document.getElementById("currentTableDisplay").textContent = tableName;

    // Update active state in sidebar
    renderTablesList(document.getElementById("tableSearch").value);

    await loadTableData();
}

// ==================== Data Operations ====================

async function loadTableData() {
    if (!currentDbName || !currentTableName) return;

    const container = document.getElementById("dataContainer");
    container.innerHTML = "<div style=\"display: flex; align-items: center; justify-content: center; height: 100%; color: #888;\">Loading data...</div>";

    try {
        let limit, offset;
        if (showAllRows) {
            limit = 999999;
            offset = 0;
        } else {
            limit = Math.max(1, rowRangeEnd - rowRangeStart + 1);
            offset = Math.max(0, rowRangeStart - 1);
        }

        const response = await databaseFetch("/api/database/table/data?dbName=" + encodeURIComponent(currentDbName) +
            "&tableName=" + encodeURIComponent(currentTableName) + "&limit=" + limit + "&offset=" + offset);
        const result = await response.json();

        if (result.error) {
            container.innerHTML = "<div style=\"display: flex; align-items: center; justify-content: center; height: 100%; color: #f44336;\">Error: " + escapeHtml(result.error) + "</div>";
            return;
        }

        currentTableData = result;
        totalRowCount = result.totalRows || result.rows.length;
        renderDataTable(result);
    } catch (error) {
        console.error("Error loading data:", error);
        container.innerHTML = "<div style=\"display: flex; align-items: center; justify-content: center; height: 100%; color: #f44336;\">Failed to load data</div>";
    }
}

function renderDataTable(data) {
    const container = document.getElementById("dataContainer");

    if (!data.columns || data.columns.length === 0) {
        container.innerHTML = '<div style="display: flex; align-items: center; justify-content: center; height: 100%; color: #666;">No data available</div>';
        return;
    }

    const totalRows = data.totalRows || data.rows.length;
    totalRowCount = totalRows;
    const displayFrom = showAllRows ? 1 : rowRangeStart;
    const displayTo = showAllRows ? totalRows : Math.min(rowRangeEnd, totalRows);

    let html = '<div class="toolbar">' +
        '<span class="toolbar-title">📊 ' + escapeHtml(currentTableName) + '</span>' +
        '<span class="toolbar-info">' + totalRows + ' total rows</span>' +
        '<span class="toolbar-info">Showing ' + displayFrom + '-' + displayTo + '</span>' +
        '<span class="toolbar-spacer"></span>';

    // In-table search
    html += '<input type="text" id="tableSearchInput" class="table-search" placeholder="🔍 Search rows..." value="' + escapeAttr(tableSearchText) + '" oninput="onTableSearch(this.value)">';

    // Range controls
    html += '<div style="display: flex; align-items: center; gap: 8px; background: #1a1a1a; border: 1px solid #333; border-radius: 8px; padding: 6px 12px;">' +
        '<span style="color: #888; font-size: 12px;">From</span>' +
        '<input type="number" id="rangeFrom" value="' + rowRangeStart + '" min="1" style="width: 60px; padding: 6px 8px; background: #252525; border: 1px solid #444; color: #e0e0e0; border-radius: 6px; font-size: 13px; text-align: center;" onkeydown="if(event.key===\'Enter\')applyRowRange()">' +
        '<span style="color: #888; font-size: 12px;">to</span>' +
        '<input type="number" id="rangeTo" value="' + rowRangeEnd + '" min="1" style="width: 60px; padding: 6px 8px; background: #252525; border: 1px solid #444; color: #e0e0e0; border-radius: 6px; font-size: 13px; text-align: center;" onkeydown="if(event.key===\'Enter\')applyRowRange()">' +
        '<button class="toolbar-btn secondary" style="padding: 6px 12px; font-size: 12px;" onclick="applyRowRange()">Apply</button>' +
    '</div>';

    // Show All button
    const allBtnClass = showAllRows ? 'primary' : 'secondary';
    const allBtnStyle = showAllRows ? 'background: #4CAF50; color: #000; border: none;' : '';
    html += '<button class="toolbar-btn ' + allBtnClass + '" style="padding: 8px 14px; font-size: 12px; ' + allBtnStyle + '" onclick="toggleShowAllRows()">' + (showAllRows ? '✅ Show All' : 'Show All Rows') + '</button>';

    html += '<button class="toolbar-btn secondary" onclick="refreshTableData()">🔄 Refresh</button>' +
        '<button class="toolbar-btn primary" onclick="showInsertModal()">➕ Insert Row</button>' +
    '</div>';

    // Get filtered and sorted rows
    let displayedRows = getDisplayedRows(data);

    // Show match count if filtering
    if (tableSearchText) {
        html += '<div style="padding: 8px 15px; background: #1a1a1a; border-bottom: 1px solid #333; color: #888; font-size: 12px;">' +
            '🔍 <span style="color: #4CAF50;">' + displayedRows.length + '</span> of ' + data.rows.length + ' rows match "' + escapeHtml(tableSearchText) + '"' +
            (displayedRows.length < data.rows.length ? ' <button onclick="clearTableSearch()" style="background: transparent; border: none; color: #2196F3; cursor: pointer; font-size: 12px; margin-left: 10px;">Clear</button>' : '') +
        '</div>';
    }

    html += '<div class="data-table-wrapper"><table class="data-table"><thead><tr>';

    // Column headers with sort
    data.columns.forEach(col => {
        const isSorted = sortColumn === col;
        const sortClass = isSorted ? (sortDirection === 'asc' ? 'sort-asc' : 'sort-desc') : '';
        html += '<th class="sortable ' + sortClass + '" onclick="toggleSort(\'' + escapeAttr(col) + '\')">' + escapeHtml(col) + '</th>';
    });
    html += '<th style="text-align: center; width: 100px;">Actions</th></tr></thead><tbody>';

    if (displayedRows.length === 0) {
        html += '<tr><td colspan="' + (data.columns.length + 1) + '" class="no-results">' +
            '<div style="font-size: 32px; margin-bottom: 10px;">🔍</div>' +
            '<div>No rows match your search</div>' +
            (tableSearchText ? '<button onclick="clearTableSearch()" style="margin-top: 10px; padding: 8px 16px; background: #333; border: 1px solid #555; color: #e0e0e0; border-radius: 6px; cursor: pointer;">Clear Search</button>' : '') +
        '</td></tr>';
    } else {
        // Rows
        displayedRows.forEach((row) => {
            const originalIndex = row._originalIndex;
            html += '<tr>';
            data.columns.forEach(col => {
                const value = row[col];
                const cellClass = getCellClass(value);
                const displayValue = formatCellValue(value);
                html += '<td class="cell-clickable ' + cellClass + '" onclick="showCellDetail(' + escapeAttr(JSON.stringify(value)) + ', &quot;' + escapeHtml(col) + '&quot;)">' + displayValue + '</td>';
            });

            // Actions
            html += '<td style="text-align: center; white-space: nowrap;">' +
                '<button class="action-btn edit" onclick="showEditModal(' + originalIndex + ')">✏️</button>' +
                '<button class="action-btn delete" onclick="confirmDelete(' + originalIndex + ')">🗑️</button>' +
            '</td></tr>';
        });
    }

    html += '</tbody></table></div>';

    container.innerHTML = html;
}

function applyRowRange() {
    const fromInput = document.getElementById("rangeFrom");
    const toInput = document.getElementById("rangeTo");
    let from = parseInt(fromInput.value) || 1;
    let to = parseInt(toInput.value) || 50;

    if (from < 1) from = 1;
    if (to < from) to = from;

    rowRangeStart = from;
    rowRangeEnd = to;
    showAllRows = false;
    loadTableData();
}

function toggleShowAllRows() {
    showAllRows = !showAllRows;
    if (showAllRows) {
        rowRangeStart = 1;
        rowRangeEnd = totalRowCount;
    } else {
        rowRangeStart = 1;
        rowRangeEnd = 250;
    }
    loadTableData();
}

// ==================== In-Table Search & Sort ====================

function getDisplayedRows(data) {
    let rows = data.rows.map((row, index) => {
        return { ...row, _originalIndex: index };
    });

    // Apply search filter
    if (tableSearchText) {
        const searchLower = tableSearchText.toLowerCase();
        rows = rows.filter(row => {
            return data.columns.some(col => {
                const value = row[col];
                if (value === null || value === undefined) return false;
                return String(value).toLowerCase().includes(searchLower);
            });
        });
    }

    // Apply sort
    if (sortColumn) {
        rows.sort((a, b) => {
            const aVal = a[sortColumn];
            const bVal = b[sortColumn];

            // Handle nulls
            if (aVal === null || aVal === undefined) return sortDirection === 'asc' ? -1 : 1;
            if (bVal === null || bVal === undefined) return sortDirection === 'asc' ? 1 : -1;

            // Try numeric comparison
            const aNum = parseFloat(aVal);
            const bNum = parseFloat(bVal);
            if (!isNaN(aNum) && !isNaN(bNum) && String(aVal).trim() !== '' && String(bVal).trim() !== '') {
                return sortDirection === 'asc' ? aNum - bNum : bNum - aNum;
            }

            // String comparison
            const aStr = String(aVal).toLowerCase();
            const bStr = String(bVal).toLowerCase();
            if (aStr < bStr) return sortDirection === 'asc' ? -1 : 1;
            if (aStr > bStr) return sortDirection === 'asc' ? 1 : -1;
            return 0;
        });
    }

    return rows;
}

function onTableSearch(value) {
    tableSearchText = value;
    if (currentTableData) {
        renderDataTable(currentTableData);
    }
}

function clearTableSearch() {
    tableSearchText = "";
    if (currentTableData) {
        renderDataTable(currentTableData);
    }
}

function toggleSort(column) {
    if (sortColumn === column) {
        sortDirection = sortDirection === 'asc' ? 'desc' : 'asc';
    } else {
        sortColumn = column;
        sortDirection = 'asc';
    }
    if (currentTableData) {
        renderDataTable(currentTableData);
    }
}

function refreshTableData() {
    loadTableData();
    showToast("Data refreshed", "success");
}

function showEmptyDataView() {
    document.getElementById("dataContainer").innerHTML = 
        "<div style=\"display: flex; align-items: center; justify-content: center; height: 100%; color: #666;\">" +
            "<div style=\"text-align: center;\">" +
                "<div style=\"font-size: 48px; margin-bottom: 15px;\">📊</div>" +
                "<div style=\"font-size: 16px;\">Select a table to view data</div>" +
            "</div>" +
        "</div>";
}

// ==================== Query Console ====================

function toggleQueryConsole() {
    const body = document.getElementById("queryBody");
    const toggle = document.getElementById("queryToggle");
    const isVisible = body.classList.toggle("open");

    toggle.textContent = isVisible ? "▲" : "▼";
}

function clearQuery() {
    document.getElementById("queryInput").value = "";
}

function insertQuickQuery(query) {
    const input = document.getElementById("queryInput");
    input.value = query + (currentTableName || "table_name");
    input.focus();
}

/**
 * Execute batch queries.
 * 
 * Main execution flow:
 * 1. Validate JSON input
 * 2. Build request object
 * 3. Send POST request to API
 * 4. Handle response (success or partial failure)
 * 5. Update UI with results
 */
async function executeBatch() {
    console.log("=== EXECUTE BATCH ===");

    // Get input
    const textarea = document.getElementById("batchQueryInput");
    const inputText = textarea.value;

    // Validate input
    updateUIState("validating");

    // Add small delay to show validating state
    await new Promise(resolve => setTimeout(resolve, 300));

    const validation = validateBatchInput(inputText);

    if (!validation.valid) {
        console.error("Validation failed:", validation.error);
        updateUIState("complete_error", { error: validation.error });
        showToast(validation.error, "error");
        return;
    }

    const hasWrites = validation.data.some(item => !/^SELECT\b/i.test(item.query.trim()));
    if (hasWrites && !window.confirm('This batch contains SQL that can modify the selected SQLite databases. Continue?')) {
        updateUIState("idle");
        return;
    }

    console.log("Validation passed:", validation.data.length, "queries");

    // Build request (no dbPath parameter - JSON-Only architecture)
    const batchRequest = buildBatchRequest(validation.data, null);
    batchRequest.confirmWrites = hasWrites;

    console.log("Batch request:", batchRequest);

    // Execute
    updateUIState("executing");

    try {
        const response = await databaseFetch("/api/database/batch/execute", {
            method: "POST",
            headers: {
                "Content-Type": "application/json"
            },
            body: JSON.stringify(batchRequest)
        });

        console.log("Response status:", response.status);

        // Check HTTP status
        if (!response.ok) {
            const errorData = await response.json();
            throw new Error(errorData.error || "HTTP " + response.status + ": " + response.statusText);
        }

        const result = await response.json();
        console.log("Batch result:", result);

        // Attach original queries to result for display purposes
        result.queries = batchRequest.queries;

        // Store result
        currentBatchResult = result;

        // Update UI based on result
        // Note: 200 OK doesn't mean all queries succeeded - check result.success
        if (result.success) {
            updateUIState("success", result);
            showToast("Batch executed successfully", "success");
        } else {
            updateUIState("partial_error", result);
            showToast("Batch stopped at query " + (result.stoppedAtIndex + 1), "error");
        }

    } catch (error) {
        console.error("Execution error:", error);
        updateUIState("complete_error", { error: error.message });
        showToast("Execution failed: " + error.message, "error");
    }
}

/**
 * Render batch execution results.
 * 
 * @param {Object} batchResult - BatchResult object from API
 */
function renderResults(batchResult) {
    const resultsContainer = document.getElementById("batchResults");

    let html = 
        "<div class=\"results-header\">" +
            "<h3>Execution Results</h3>" +
            "<div class=\"results-stats\">" +
                "<span class=\"stat success\">✅ " + batchResult.successfulQueries + " Succeeded</span>" +
                "<span class=\"stat failed\">❌ " + batchResult.failedQueries + " Failed</span>" +
                "<span class=\"stat time\">⏱️ " + batchResult.executionTimeMs + "ms</span>" +
            "</div>" +
        "</div>" +
        "<div class=\"results-table-wrapper\">" +
            "<table class=\"results-table\">" +
                "<thead>" +
                    "<tr>" +
                        "<th>#</th>" +
                        "<th>Database</th>" +
                        "<th>Status</th>" +
                        "<th>Query</th>" +
                        "<th>Result</th>" +
                        "<th>Time</th>" +
                    "</tr>" +
                "</thead>" +
                '<tbody>';

    batchResult.queryResults.forEach((result, index) => {
        const statusClass = result.success ? 'success' : 'error';
        const statusIcon = result.success ? '✅' : '❌';

        // Get database name from original queries (if available)
        const dbName = batchResult.queries && batchResult.queries[index] ? 
            batchResult.queries[index].db || 'N/A' : 'N/A';

        // Get query text (truncate for display - allow more chars for 2 lines)
        const queryDisplay = batchResult.queries && batchResult.queries[index] ? 
            batchResult.queries[index].query : 'N/A';
        const queryTruncated = queryDisplay.length > 150 ? 
            queryDisplay.substring(0, 150) + '...' : queryDisplay;

        // Format result
        let resultDisplay = '';
        if (result.success) {
            if (result.resultRows && result.resultRows.length > 0) {
                resultDisplay = result.resultRows.length + ' rows returned';
            } else if (result.rowsAffected !== null && result.rowsAffected !== undefined) {
                resultDisplay = result.rowsAffected + ' rows affected';
            } else {
                resultDisplay = 'Success';
            }
        } else {
            resultDisplay = '<span class="error-text">' + escapeHtml(result.error) + '</span>';
        }

        html += 
            '<tr class="result-row ' + statusClass + '">' +
                '<td>' + (index + 1) + '</td>' +
                '<td><code>' + escapeHtml(dbName) + '</code></td>' +
                '<td><span class="status-badge ' + statusClass + '">' + statusIcon + '</span></td>' +
                '<td class="query-cell" title="' + escapeAttr(queryDisplay) + '">' +
                    '<code>' + escapeHtml(queryTruncated) + '</code>' +
                '</td>' +
                '<td>' + resultDisplay + '</td>' +
                '<td>' + result.executionTimeMs + 'ms</td>' +
            '</tr>';
    });

    html += 
                '</tbody>' +
            '</table>' +
        '</div>';

    resultsContainer.innerHTML = html;
}

async function executeQuery() {
    const query = document.getElementById("queryInput").value.trim();

    if (!query) {
        showToast("Please enter a query", "error");
        return;
    }

    if (!currentDbName) {
        showToast("Please select a database first", "error");
        return;
    }

    const container = document.getElementById("dataContainer");
    container.innerHTML = "<div style=\"display: flex; align-items: center; justify-content: center; height: 100%; color: #888;\">Executing query...</div>";

    try {
        const formData = new URLSearchParams();
        formData.append("dbName", currentDbName);
        formData.append("query", query);

        const response = await databaseFetch("/api/database/query", {
            method: "POST",
            headers: { "Content-Type": "application/x-www-form-urlencoded" },
            body: formData
        });

        const result = await response.json();

        if (result.error) {
            container.innerHTML = "<div style=\"padding: 20px;\"><div style=\"background: #3a1a1a; border: 1px solid #f44336; border-radius: 8px; padding: 15px;\">" +
                "<div style=\"color: #f44336; font-weight: 600; margin-bottom: 10px;\">❌ Query Error</div>" +
                "<pre style=\"color: #ff8a80; font-family: monospace; white-space: pre-wrap; margin: 0;\">" + escapeHtml(result.error) + "</pre>" +
            "</div></div>";
            return;
        }

        currentTableName = "Query Result";
        currentTableData = result;
        document.getElementById("currentTableDisplay").textContent = "Query Result";
        renderDataTable(result);
        showToast("Query executed successfully", "success");
    } catch (error) {
        console.error("Error executing query:", error);
        container.innerHTML = "<div style=\"display: flex; align-items: center; justify-content: center; height: 100%; color: #f44336;\">Failed to execute query</div>";
    }
}

// ==================== CRUD Submissions ====================

async function submitInsert() {
    const values = {};

    currentTableData.columns.forEach(col => {
        const input = document.getElementById("insert_" + col);
        if (input) {
            const value = input.value.trim();
            values[col] = value === "" ? null : value;
        }
    });

    try {
        const response = await databaseFetch("/api/database/insert-row", {
            method: "POST",
            headers: { "Content-Type": "application/json" },
            body: JSON.stringify({
                dbName: currentDbName,
                tableName: currentTableName,
                values: values
            })
        });

        const result = await response.json();

        if (result.success) {
            closeModal();
            showToast("Row inserted successfully!", "success");
            loadTableData();
            loadRecentChanges();
        } else {
            showToast("Error: " + (result.error || "Insert failed"), "error");
        }
    } catch (error) {
        console.error("Error inserting row:", error);
        showToast("Failed to insert row", "error");
    }
}

async function submitEdit(rowIndex) {
    const row = currentTableData.rows[rowIndex];

    if (!row) {
        showToast("Cannot identify row for update", "error");
        return;
    }

    // Collect updated values from form
    const updates = {};
    currentTableData.columns.forEach(col => {
        const input = document.getElementById("edit_" + col);
        if (input) {
            const value = input.value.trim();
            updates[col] = value === "" ? null : value;
        }
    });

    // Build original row object for composite key identification
    const originalRow = {};
    currentTableData.columns.forEach(col => {
        originalRow[col] = row[col];
    });

    console.log("=== SUBMIT EDIT (V2 - Composite Key Support) ===");
    console.log("Original Row:", originalRow);
    console.log("Updates:", updates);

    try {
        // Use V2 endpoint that supports composite primary keys
        const response = await databaseFetch("/api/database/update-row-v2", {
            method: "POST",
            headers: { "Content-Type": "application/json" },
            body: JSON.stringify({
                dbName: currentDbName,
                tableName: currentTableName,
                originalRow: originalRow,
                updates: updates
            })
        });

        const result = await response.json();

        if (result.success) {
            closeModal();
            showToast("Row updated successfully!", "success");
            if (result.usedCompositeKey) {
                console.log("Update used composite primary key:", result.primaryKeyColumns);
            }
            loadTableData();
            loadRecentChanges();
        } else {
            showToast("Error: " + (result.error || "Update failed"), "error");
        }
    } catch (error) {
        console.error("Error updating row:", error);
        showToast("Failed to update row", "error");
    }
}

async function submitDelete(rowIndex) {
    const row = currentTableData.rows[rowIndex];

    if (!row) {
        showToast("Cannot identify row for deletion", "error");
        return;
    }

    // Build original row object for composite key identification
    const originalRow = {};
    currentTableData.columns.forEach(col => {
        originalRow[col] = row[col];
    });

    console.log("=== SUBMIT DELETE (V2 - Composite Key Support) ===");
    console.log("Original Row:", originalRow);

    try {
        // Use V2 endpoint that supports composite primary keys
        const response = await databaseFetch("/api/database/delete-row-v2", {
            method: "POST",
            headers: { 'Content-Type': 'application/json' },
            body: JSON.stringify({
                dbName: currentDbName,
                tableName: currentTableName,
                originalRow: originalRow
            })
        });

        const result = await response.json();

        if (result.success) {
            closeModal();
            showToast("Row deleted successfully!", "success");
            loadTableData();
            loadRecentChanges();
        } else {
            showToast("Error: " + (result.error || "Delete failed"), "error");
        }
    } catch (error) {
        console.error("Error deleting row:", error);
        showToast("Failed to delete row", "error");
    }
}

// ==================== Utilities ====================

function formatBytes(bytes) {
    if (!bytes || bytes === 0) return "0 B";
    const k = 1024;
    const sizes = ["B", "KB", "MB", "GB"];
    const i = Math.floor(Math.log(bytes) / Math.log(k));
    return (bytes / Math.pow(k, i)).toFixed(1) + " " + sizes[i];
}

function getCellClass(value) {
    if (value === null || value === undefined) return "cell-null";
    if (typeof value === "number") return "cell-number";
    if (isValidJSON(String(value))) return "cell-json";
    return "";
}

function formatCellValue(value) {
    if (value === null || value === undefined) return '<i>NULL</i>';
    const str = String(value);
    if (str.length > 50) return escapeHtml(str.substring(0, 50)) + '...';
    return escapeHtml(str);
}

function isValidJSON(str) {
    if (!str || str === "" || typeof str !== "string") return false;
    try {
        const parsed = JSON.parse(str);
        return typeof parsed === "object";
    } catch (e) {
        return false;
    }
}

function formatJSON(str) {
    try {
        return JSON.stringify(JSON.parse(str), null, 2);
    } catch (e) {
        return str;
    }
}

function toggleCellFormat() {
    const content = document.getElementById("cellContent");
    if (window.cellIsFormatted) {
        content.textContent = window.cellOriginalValue;
        window.cellIsFormatted = false;
    } else {
        content.textContent = formatJSON(window.cellOriginalValue);
        window.cellIsFormatted = true;
    }
}

function copyCellContent() {
    const content = document.getElementById("cellContent");
    navigator.clipboard.writeText(content.textContent)
        .then(() => showToast("Copied to clipboard!", "success"))
        .catch(() => showToast("Failed to copy", "error"));
}

function escapeHtml(str) {
    if (str === null || str === undefined) return "";
    const div = document.createElement("div");
    div.textContent = String(str);
    return div.innerHTML;
}

function escapeAttr(str) {
    if (str === null || str === undefined) return "";
    return String(str).replace(/"/g, "&quot;").replace(/'/g, "&#39;");
}

function showLoading(elementId) {
    // Helper for showing loading state
}

function showToast(message, type = "info") {
    const existing = document.querySelector(".toast");
    if (existing) existing.remove();

    const toast = document.createElement("div");
    toast.className = "toast " + type;
    toast.textContent = message;
    document.body.appendChild(toast);

    setTimeout(() => toast.remove(), 3000);
}


/**
 * Toggle batch executor section (expand/collapse).
 */
function toggleBatchExecutor() {
    const body = document.getElementById("batchBody");
    const toggle = document.getElementById("batchToggle");

    if (body.classList.contains("open")) {
        body.classList.remove("open");
        toggle.textContent = "▼";
    } else {
        body.classList.add("open");
        toggle.textContent = "▲";
    }
}

/**
 * Generate UUID v4.
 */
function generateUUID() {
    return "xxxxxxxx-xxxx-4xxx-yxxx-xxxxxxxxxxxx".replace(/[xy]/g, function(c) {
        const r = Math.random() * 16 | 0;
        const v = c === "x" ? r : (r & 0x3 | 0x8);
        return v.toString(16);
    });
}

/**
 * Validate batch query input.
 * 
 * CRITICAL: Enforces mandatory 'db' field for every query.
 * 
 * @param {string} inputText - Raw text from textarea
 * @returns {Object} - { valid: boolean, error: string|null, data: array|null }
 */
function validateBatchInput(inputText) {
    // Step 1: Check if input is empty
    if (!inputText || inputText.trim() === '') {
        return {
            valid: false,
            error: "Input is empty. Please provide a JSON array of queries.",
            data: null
        };
    }

    // Step 2: Parse JSON
    let parsedData;
    try {
        parsedData = JSON.parse(inputText);
    } catch (e) {
        return {
            valid: false,
            error: "Invalid JSON: " + e.message,
            data: null
        };
    }

    // Step 3: Check if it's an array
    if (!Array.isArray(parsedData)) {
        return {
            valid: false,
            error: "Input must be a JSON array of query objects.",
            data: null
        };
    }

    // Step 4: Check if array is empty
    if (parsedData.length === 0) {
        return {
            valid: false,
            error: "Query array is empty. Please provide at least one query.",
            data: null
        };
    }

    // Step 5: Check array size limit
    if (parsedData.length > 100) {
        return {
            valid: false,
            error: "Too many queries (" + parsedData.length + "). Maximum is 100 queries per batch.",
            data: null
        };
    }

    // Step 6: Validate each query object - CRITICAL: Check for 'db' field
    for (let i = 0; i < parsedData.length; i++) {
        const queryObj = parsedData[i];

        // Check if it's an object
        if (typeof queryObj !== "object" || queryObj === null || Array.isArray(queryObj)) {
            return {
                valid: false,
                error: "Query at index " + i + " is not an object.",
                data: null
            };
        }

        // CRITICAL: Check if 'db' field exists
        if (!queryObj.db) {
            return {
                valid: false,
                error: "Validation Error: Query at index " + i + " is missing required " + "'db'" + " field.",
                data: null
            };
        }

        // Check if 'db' is a string
        if (typeof queryObj.db !== 'string') {
            return {
                valid: false,
                error: "Query at index " + i + " has non-string " + "'db'" + " field.",
                data: null
            };
        }

        // Check if 'db' is not empty
        if (queryObj.db.trim() === '') {
            return {
                valid: false,
                error: "Query at index " + i + " has empty " + "'db'" + " field.",
                data: null
            };
        }

        // Check if 'query' field exists
        if (!queryObj.query) {
            return {
                valid: false,
                error: "Query at index " + i + " is missing the " + "'query'" + " field.",
                data: null
            };
        }

        // Check if 'query' is a string
        if (typeof queryObj.query !== 'string') {
            return {
                valid: false,
                error: "Query at index " + i + " has non-string " + "'query'" + " field.",
                data: null
            };
        }

        // Check if query is not empty
        if (queryObj.query.trim() === "") {
            return {
                valid: false,
                error: "Query at index " + i + " is empty.",
                data: null
            };
        }

        // Check query length
        if (queryObj.query.length > 10000) {
            return {
                valid: false,
                error: "Query at index " + i + " is too long (" + queryObj.query.length + " characters). Maximum is 10,000.",
                data: null
            };
        }
    }

    // Step 7: All validations passed
    return {
        valid: true,
        error: null,
        data: parsedData
    };
}

/**
 * Build batch request object for API.
 * 
 * @param {Array} queries - Array of query objects (already validated)
 * @returns {Object} - Complete batch request object
 */
function buildBatchRequest(queries) {
    return {
        queries: queries,
        batchId: generateUUID(),
        timestamp: Date.now()
    };
}

/**
 * Update UI based on current state.
 * 
 * @param {string} newState - One of: idle, validating, executing, success, partial_error, complete_error
 * @param {Object} data - Optional data for the state (e.g., batch result)
 */
function updateUIState(newState, data = {}) {
    batchExecutorState = newState;

    const textarea = document.getElementById("batchQueryInput");
    const executeBtn = document.getElementById("executeBatchBtn");
    const statusContainer = document.getElementById("batchStatus");
    const resultsContainer = document.getElementById("batchResults");

    // Reset containers
    statusContainer.innerHTML = "";

    switch (newState) {
        case "idle":
            textarea.disabled = false;
            executeBtn.disabled = false;
            executeBtn.innerHTML = "▶️ Execute Batch";
            resultsContainer.innerHTML = "";
            break;

        case "validating":
            textarea.disabled = true;
            executeBtn.disabled = true;
            executeBtn.innerHTML = "<span class=\"spinner\"></span> Validating...";
            break;

        case "executing":
            textarea.disabled = true;
            executeBtn.disabled = true;
            executeBtn.innerHTML = "<span class=\"spinner\"></span> Executing...";
            statusContainer.innerHTML = 
                '<div class="status-box executing">' +
                    '<div class="status-icon">⏳</div>' +
                    '<div class="status-text">Executing batch queries...</div>' +
                    '<div class="progress-bar"><div class="progress-fill"></div></div>' +
                '</div>';
            break;

        case 'success':
            textarea.disabled = false;
            executeBtn.disabled = false;
            executeBtn.innerHTML = '▶️ Execute Batch';
            statusContainer.innerHTML = 
                '<div class="status-box success">' +
                    '<div class="status-icon">✅</div>' +
                    '<div class="status-text">' +
                        'All ' + data.totalQueries + ' queries executed successfully in ' + data.executionTimeMs + 'ms' +
                    '</div>' +
                '</div>';
            renderResults(data);
            break;

        case 'partial_error':
            textarea.disabled = false;
            executeBtn.disabled = false;
            executeBtn.innerHTML = '▶️ Execute Batch';
            statusContainer.innerHTML = 
                '<div class="status-box partial-error">' +
                    '<div class="status-icon">⚠️</div>' +
                    '<div class="status-text">' +
                        'Batch stopped at query ' + (data.stoppedAtIndex + 1) + ' of ' + data.totalQueries + '<br>' +
                        '<strong>' + data.successfulQueries + ' succeeded</strong>, ' +
                        '<strong>' + data.failedQueries + ' failed</strong>' +
                    '</div>' +
                '</div>';
            renderResults(data);
            break;

        case 'complete_error':
            textarea.disabled = false;
            executeBtn.disabled = false;
            executeBtn.innerHTML = '▶️ Execute Batch';
            statusContainer.innerHTML = 
                '<div class="status-box error">' +
                    '<div class="status-icon">❌</div>' +
                    '<div class="status-text">' +
                        escapeHtml(data.error || 'An error occurred') +
                    '</div>' +
                '</div>';
            resultsContainer.innerHTML = '';
            break;
    }
}


// ==================== CRUD Modals ====================

function showInsertModal() {
    if (!currentTableData || !currentTableData.columns) {
        showToast("Please select a table first", "error");
        return;
    }

    let formFields = currentTableData.columns.map(col => {
        return '<div class="form-group">' +
            '<label class="form-label">' + escapeHtml(col) + '</label>' +
            '<input type="text" class="form-input" id="insert_' + escapeHtml(col) + '" placeholder="Enter value or leave empty for NULL">' +
        '</div>';
    }).join('');

    showModal('➕ Insert New Row', formFields, [
        { text: 'Cancel', class: 'secondary', onclick: 'closeModal()' },
        { text: 'Insert', class: 'primary', onclick: 'submitInsert()' }
    ]);
}

async function showEditModal(rowIndex) {
    if (!currentTableData || !currentTableData.rows[rowIndex]) {
        showToast("Row data not found", "error");
        return;
    }

    const row = currentTableData.rows[rowIndex];

    // Fetch schema to identify primary key columns
    let pkColumns = [];
    let hasCompositeKey = false;
    try {
        const schemaResponse = await databaseFetch("/api/database/table/schema?dbName=" + encodeURIComponent(currentDbName) + "&tableName=" + encodeURIComponent(currentTableName));
        const schemaData = await schemaResponse.json();
        if (schemaData.primaryKeyColumns) {
            pkColumns = schemaData.primaryKeyColumns.map(pk => pk.name.toLowerCase());
            hasCompositeKey = schemaData.hasCompositeKey || false;
        } else if (schemaData.primaryKeyColumn) {
            pkColumns = [schemaData.primaryKeyColumn.toLowerCase()];
        }
        console.log("Primary key columns:", pkColumns, "Composite:", hasCompositeKey);
    } catch (e) {
        console.warn("Could not fetch schema for PK detection:", e);
    }

    let formFields = '';

    // Add info banner if composite key
    if (hasCompositeKey) {
        formFields += '<div style="background: #1a3a2a; border: 1px solid #4CAF50; border-radius: 6px; padding: 10px; margin-bottom: 15px;">' +
            '<span style="color: #4CAF50;">ℹ️</span> ' +
            '<span style="color: #a0a0a0; font-size: 12px;">This table has a composite primary key (' + pkColumns.join(', ') + '). Key columns are read-only.</span>' +
        '</div>';
    }

    formFields += currentTableData.columns.map(col => {
        const value = row[col];
        const displayValue = value === null || value === undefined ? '' : String(value);
        const isPkColumn = pkColumns.includes(col.toLowerCase());
        const readonlyAttr = isPkColumn ? 'readonly' : '';
        const inputStyle = isPkColumn ? 'background: #2a2a2a; color: #888; cursor: not-allowed;' : '';
        const labelExtra = isPkColumn ? ' <span style="color: #4CAF50; font-size: 10px;">🔑 PK</span>' : '';

        return '<div class="form-group">' +
            '<label class="form-label">' + escapeHtml(col) + labelExtra + '</label>' +
            '<input type="text" class="form-input" id="edit_' + escapeHtml(col) + '" value="' + escapeAttr(displayValue) + '" ' + readonlyAttr + ' style="' + inputStyle + '">' +
        '</div>';
    }).join('');

    showModal('✏️ Edit Row', formFields, [
        { text: 'Cancel', class: 'secondary', onclick: 'closeModal()' },
        { text: 'Save Changes', class: 'primary', onclick: 'submitEdit(' + rowIndex + ')' }
    ], rowIndex);
}

function confirmDelete(rowIndex) {
    if (!currentTableData || !currentTableData.rows[rowIndex]) {
        showToast("Row data not found", "error");
        return;
    }

    const row = currentTableData.rows[rowIndex];
    const firstCol = currentTableData.columns[0];
    const preview = row[firstCol];

    showModal('🗑️ Confirm Delete', 
        '<div style="text-align: center; padding: 20px;">' +
            '<div style="font-size: 48px; margin-bottom: 15px;">⚠️</div>' +
            '<div style="color: #e0e0e0; margin-bottom: 10px;">Are you sure you want to delete this row?</div>' +
            '<div style="color: #888; font-size: 13px; margin-top: 2px; overflow: hidden; text-overflow: ellipsis; white-space: nowrap;">' + escapeHtml(firstCol) + ': ' + escapeHtml(String(preview)) + '</div>' +
        '</div>',
        [
            { text: 'Cancel', class: 'secondary', onclick: 'closeModal()' },
            { text: 'Delete', class: 'delete', onclick: 'submitDelete(' + rowIndex + ')' }
        ]
    );
}

function showCellDetail(value, columnName) {
    const displayValue = value === null || value === undefined ? 'NULL' : String(value);
    const isJson = isValidJSON(displayValue);

    let content = '<div style="background: #1a1a1a; border-radius: 8px; padding: 15px; max-height: 400px; overflow: auto;">' +
        '<pre id="cellContent" style="color: #e0e0e0; font-family: monospace; font-size: 13px; white-space: pre-wrap; word-break: break-all; margin: 0;">' + 
        escapeHtml(isJson ? formatJSON(displayValue) : displayValue) + '</pre></div>';

    const buttons = [
        { text: 'Copy', class: 'secondary', onclick: 'copyCellContent()' }
    ];

    if (isJson) {
        buttons.unshift({ text: '🎨 Toggle Format', class: 'secondary', onclick: 'toggleCellFormat()' });
    }

    buttons.push({ text: 'Close', class: 'primary', onclick: 'closeModal()' });

    window.cellOriginalValue = displayValue;
    window.cellIsFormatted = isJson;

    showModal('📋 ' + columnName, content, buttons);
}

// ==================== Modal Helpers ====================

function showModal(title, content, buttons, editRowIndex = null) {
    window.currentEditRowIndex = editRowIndex;

    const buttonsHtml = buttons.map(btn => {
        let btnClass = "toolbar-btn " + btn.class;
        if (btn.class === "delete") btnClass = "action-btn delete";
        return '<button class="' + btnClass + '" onclick="' + btn.onclick + '">' + btn.text + '</button>';
    }).join("");

    const modal = '<div class="modal-overlay" id="modal" onclick="handleModalClick(event)">' +
        '<div class="modal-content" onclick="event.stopPropagation()">' +
            '<div class="modal-header">' +
                '<span class="modal-title">' + title + '</span>' +
                '<button class="modal-close" onclick="closeModal()">×</button>' +
            '</div>' +
            '<div class="modal-body">' + content + '</div>' +
            '<div class="modal-footer">' + buttonsHtml + '</div>' +
        '</div>' +
    '</div>';

    document.body.insertAdjacentHTML('beforeend', modal);
}

function closeModal() {
    const modal = document.getElementById("modal");
    if (modal) modal.remove();
}

function handleModalClick(event) {
    if (event.target.id === "modal") closeModal();
}

/**
 * Clear the batch query input textarea.
 */
function clearBatchInput() {
    const textarea = document.getElementById("batchQueryInput");
    if (textarea) {
        textarea.value = "";
        showToast("Input cleared", "success");
    }
}

/**
 * Show batch execution history.
 * 
 * Fetches history from /api/database/batch/history and displays in a modal.
 */
async function showBatchHistory() {
    // Show loading state
    showModal('📜 Batch History', 
        '<div style="text-align: center; padding: 30px;">' +
            '<div style="font-size: 48px; margin-bottom: 15px;">⏳</div>' +
            '<div style="color: #e0e0e0;">Loading history...</div>' +
        '</div>',
        [{ text: 'Close', class: 'primary', onclick: 'closeModal()' }]
    );

    try {
        const response = await databaseFetch('/api/database/batch/history');
        const history = await response.json();

        // Close loading modal
        closeModal();

        if (history.error) {
            showModal('📜 Batch History', 
                '<div style="text-align: center; padding: 30px;">' +
                    '<div style="font-size: 48px; margin-bottom: 15px;">❌</div>' +
                    '<div style="color: #f44336;">Error loading history</div>' +
                    '<div style="color: #888; font-size: 13px; margin-top: 10px;">' + escapeHtml(history.error) + '</div>' +
                '</div>',
                [{ text: 'Close', class: 'primary', onclick: 'closeModal()' }]
            );
            return;
        }

        if (!Array.isArray(history) || history.length === 0) {
            showModal('📜 Batch History', 
                '<div style="text-align: center; padding: 30px;">' +
                    '<div style="font-size: 48px; margin-bottom: 15px;">📜</div>' +
                    '<div style="color: #e0e0e0; margin-bottom: 10px;">No batch history yet</div>' +
                    '<div style="color: #888; font-size: 13px;">Execute a batch query to see history here.</div>' +
                '</div>',
                [{ text: 'Close', class: 'primary', onclick: 'closeModal()' }]
            );
            return;
        }

        // Build history list HTML
        let historyHtml = '<div style="max-height: 400px; overflow-y: auto;">';

        history.forEach((entry, index) => {
            const date = new Date(entry.timestamp);
            const timeStr = date.toLocaleString();
            const statusIcon = entry.result && entry.result.success ? '✅' : '❌';
            const statusClass = entry.result && entry.result.success ? 'success' : 'error';

            historyHtml += 
                '<div class="history-entry" style="background: #1a1a1a; border: 1px solid #333; border-radius: 8px; padding: 12px; margin-bottom: 10px; cursor: pointer;" onclick="loadHistoryEntry(\'' + entry.batchId + '\')">' +
                    '<div style="display: flex; justify-content: space-between; align-items: center; margin-bottom: 8px;">' +
                        '<span style="color: #e0e0e0; font-weight: 600;">' + statusIcon + ' Batch #' + (index + 1) + '</span>' +
                        '<span style="color: #888; font-size: 12px;">' + timeStr + '</span>' +
                    '</div>' +
                    '<div style="display: flex; gap: 15px; font-size: 13px;">' +
                        '<span style="color: #4CAF50;">✓ ' + entry.successfulQueries + ' passed</span>' +
                        '<span style="color: #f44336;">✗ ' + entry.failedQueries + ' failed</span>' +
                        '<span style="color: #888;">⏱ ' + entry.executionTimeMs + 'ms</span>' +
                    '</div>' +
                    (entry.description ? '<div style="color: #888; font-size: 12px; margin-top: 8px; font-style: italic;">' + escapeHtml(entry.description) + '</div>' : '') +
                '</div>';
        });

        historyHtml += '</div>';

        showModal('📜 Batch History (' + history.length + ' entries)', 
            historyHtml,
            [
                { text: 'Clear History', class: 'secondary', onclick: 'clearBatchHistory()' },
                { text: 'Close', class: 'primary', onclick: 'closeModal()' }
            ]
        );

    } catch (error) {
        console.error('Error loading batch history:', error);
        closeModal();
        showModal('📜 Batch History', 
            '<div style="text-align: center; padding: 30px;">' +
                '<div style="font-size: 48px; margin-bottom: 15px;">❌</div>' +
                '<div style="color: #f44336;">Failed to load history</div>' +
                '<div style="color: #888; font-size: 13px; margin-top: 10px;">' + escapeHtml(error.message) + '</div>' +
            '</div>',
            [{ text: 'Close', class: 'primary', onclick: 'closeModal()' }]
        );
    }
}

/**
 * Load a history entry into the batch query input.
 */
async function loadHistoryEntry(batchId) {
    try {
        const response = await databaseFetch('/api/database/batch/history/' + encodeURIComponent(batchId));
        const entry = await response.json();

        if (entry.error) {
            showToast('Failed to load batch: ' + entry.error, 'error');
            return;
        }

        // Convert queries to JSON format for textarea
        const queriesJson = entry.queries.map(q => ({
            db: q.db,
            query: q.query
        }));

        document.getElementById('batchQueryInput').value = JSON.stringify(queriesJson, null, 2);
        closeModal();
        showToast('Batch loaded from history', 'success');

    } catch (error) {
        console.error('Error loading history entry:', error);
        showToast('Failed to load batch', 'error');
    }
}

/**
 * Clear all batch execution history.
 */
async function clearBatchHistory() {
    if (!confirm('Clear all batch execution history?')) return;

    try {
        const response = await databaseFetch('/api/database/batch/history/clear', { method: 'POST' });
        const result = await response.json();

        if (result.success) {
            closeModal();
            showToast('History cleared', 'success');
        } else {
            showToast('Failed to clear history: ' + (result.error || 'Unknown error'), 'error');
        }
    } catch (error) {
        console.error('Error clearing history:', error);
        showToast('Failed to clear history', 'error');
    }
}

/**
 * Setup drag and drop event listeners for file upload.
 */
function setupDragAndDrop() {
    const dropZone = document.getElementById("batchDropZone");
    const fileInput = document.getElementById("batchFileInput");

    if (!dropZone || !fileInput) {
        console.warn("Drag & drop elements not found");
        return;
    }

    ['dragenter', 'dragover', 'dragleave', 'drop'].forEach(eventName => {
        dropZone.addEventListener(eventName, preventDefaults, false);
        document.body.addEventListener(eventName, preventDefaults, false);
    });

    ['dragenter', 'dragover'].forEach(eventName => {
        dropZone.addEventListener(eventName, () => dropZone.classList.add('dragover'), false);
    });

    ['dragleave', 'drop'].forEach(eventName => {
        dropZone.addEventListener(eventName, () => dropZone.classList.remove('dragover'), false);
    });

    dropZone.addEventListener('drop', (e) => {
        const files = e.dataTransfer.files;
        if (files.length > 0) {
            processBatchFile(files[0]);
        }
    }, false);

    dropZone.addEventListener('click', () => fileInput.click(), false);

    fileInput.addEventListener('change', function() {
        if (this.files.length > 0) {
            processBatchFile(this.files[0]);
        }
        this.value = '';
    }, false);
}

function preventDefaults(e) {
    e.preventDefault();
    e.stopPropagation();
}

/**
 * Process uploaded JSON file and populate the batch input.
 *
 * @param {File} file - The uploaded file object
 */
function processBatchFile(file) {
    if (!file.name.toLowerCase().endsWith('.json')) {
        showToast("Error: Please upload a .json file", "error");
        return;
    }

    if (file.size > 1024 * 1024) {
        showToast("Error: File too large. Maximum size is 1MB", "error");
        return;
    }

    const reader = new FileReader();

    reader.onload = function(e) {
        try {
            const data = JSON.parse(e.target.result);

            if (!Array.isArray(data)) {
                showToast("Error: JSON must be an array of query objects", "error");
                return;
            }

            if (data.length === 0) {
                showToast("Error: JSON array is empty", "error");
                return;
            }

            const firstItem = data[0];
            if (!firstItem.db || !firstItem.query) {
                showToast("Warning: Query objects should have 'db' and 'query' fields", "error");
                return;
            }

            document.getElementById("batchQueryInput").value = JSON.stringify(data, null, 2);
            updateUIState("idle");
            showToast("Loaded " + file.name + " with " + data.length + " queries", "success");
        } catch (error) {
            showToast("Error parsing JSON: " + error.message, "error");
        }
    };

    reader.onerror = function() {
        showToast("Error reading file", "error");
    };

    reader.readAsText(file);
}

/**
 * Load example batch into textarea.
 * 
 * Demonstrates multi-database batch execution with proper JSON format.
 */
function loadExampleBatch() {
    const exampleJson = [
        {
            db: "user_db",
            query: "INSERT INTO users (name, email) VALUES ('Alice', 'alice@example.com')"
        },
        {
            db: "user_db",
            query: "INSERT INTO users (name, email) VALUES ('Bob', 'bob@example.com')"
        },
        {
            db: "settings_db",
            query: "UPDATE config SET value = '1' WHERE key = 'feature_enabled'"
        }
    ];

    const jsonString = JSON.stringify(exampleJson, null, 2);
    document.getElementById("batchQueryInput").value = jsonString;

    showToast("Example batch loaded", "success");
}
