let allPreferences = [];
let filteredPreferences = [];
let fileCounts = {};
let currentSelectedFile = 'all';
let currentEditData = null;
let pendingDeleteData = null;

// Pagination settings
let PAGE_SIZE = 100;
let currentPage = 0;
let displayedCount = 0;
let searchDebounceTimer = null;
let fileSearchDebounceTimer = null;
let isSearching = false;

function createElement(tag, className, text) {
    var element = document.createElement(tag);
    if (className) element.className = className;
    if (text !== undefined) element.textContent = text;
    return element;
}

function createButton(className, text, handler) {
    var button = createElement('button', className, text);
    button.type = 'button';
    button.addEventListener('click', handler);
    return button;
}

async function fetchJson(url, options) {
    const response = await fetch(url, options);
    let data;
    try {
        data = await response.json();
    } catch (_) {
        throw new Error('Invalid JSON response (HTTP ' + response.status + ')');
    }
    if (!response.ok) throw new Error(data && (data.error || data.message) || 'HTTP ' + response.status);
    return data;
}

function showEmptyState(container, heading, detail, emoji) {
    var state = createElement('div', 'sp-empty-state');
    state.append(createElement('div', 'emoji', emoji), createElement('h3', '', heading), createElement('p', '', detail));
    container.replaceChildren(state);
}

// Debounce function for search
function debouncedSearch() {
    if (searchDebounceTimer) {
        clearTimeout(searchDebounceTimer);
    }
    // Show searching indicator
    var searchInput = document.getElementById('searchInput');
    searchInput.classList.add('searching');

    searchDebounceTimer = setTimeout(function() {
        searchInput.classList.remove('searching');
        filterPreferences();
    }, 300);
}

// Load preferences
async function loadPreferences() {
    try {
        var loading = createElement('div', 'sp-loading');
        loading.append(createElement('div', 'spinner'), createElement('div', '', 'Loading preferences...'));
        document.getElementById('prefsContainer').replaceChildren(loading);

        allPreferences = await fetchJson('/api/sharedprefs/all');

        // Calculate file counts
        fileCounts = Object.create(null);
        allPreferences.forEach(function(pref) {
            fileCounts[pref.fileName] = (fileCounts[pref.fileName] || 0) + 1;
        });

        // Update stats
        const uniqueFiles = Object.keys(fileCounts);
        const uniqueTypes = [...new Set(allPreferences.map(function(p) { return p.type; }))];

        document.getElementById('statFiles').textContent = uniqueFiles.length;
        document.getElementById('statEntries').textContent = allPreferences.length;
        document.getElementById('statTypes').textContent = uniqueTypes.length;
        document.getElementById('headerSubtitle').textContent = uniqueFiles.length + ' files • ' + allPreferences.length + ' entries';

        // Update file list
        renderFileList();

        // Update type stats
        renderTypeStats();

        // Load recent changes
        loadRecentChanges();

        // Filter and display
        filterPreferences();

    } catch (error) {
        console.error('Error loading preferences:', error);
        showEmptyState(document.getElementById('prefsContainer'), 'Error Loading', error.message, '❌');
    }
}

// Render file list
function renderFileList() {
    var fileSearch = document.getElementById('fileSearch').value.toLowerCase();
    var files = Object.keys(fileCounts).sort();

    if (fileSearch) {
        files = files.filter(function(f) { return f.toLowerCase().indexOf(fileSearch) !== -1; });
    }

    var items = document.createDocumentFragment();
    function addFileItem(file, label, icon, count) {
        var item = createElement('div', 'sp-file-item' + (currentSelectedFile === file ? ' active' : ''));
        item.tabIndex = 0;
        item.append(createElement('span', 'icon', icon), createElement('span', 'name', label), createElement('span', 'count', count));
        item.addEventListener('click', function() { selectFile(file); });
        item.addEventListener('keydown', function(event) {
            if (event.key === 'Enter' || event.key === ' ') {
                event.preventDefault();
                selectFile(file);
            }
        });
        items.appendChild(item);
    }
    addFileItem('all', 'All Files', '📂', allPreferences.length);
    files.forEach(function(file) {
        addFileItem(file, file, '📄', fileCounts[file]);
    });

    document.getElementById('fileList').replaceChildren(items);
}

// Render type stats
function renderTypeStats() {
    var typeCounts = Object.create(null);
    allPreferences.forEach(function(pref) {
        typeCounts[pref.type] = (typeCounts[pref.type] || 0) + 1;
    });

    var items = document.createDocumentFragment();
    var types = ['String', 'Int', 'Long', 'Float', 'Boolean', 'StringSet'];
    types.forEach(function(type) {
        var count = typeCounts[type] || 0;
        if (count > 0) {
            var item = createElement('div', 'sp-file-item');
            var badgeClass = ['String', 'Int', 'Long', 'Float', 'Boolean', 'StringSet'].includes(type)
                ? type.toLowerCase()
                : 'string';
            item.append(createElement('span', 'sp-type-badge ' + badgeClass, type), createElement('span', 'name'), createElement('span', 'count', count));
            item.addEventListener('click', function() { filterByType(type); });
            items.appendChild(item);
        }
    });

    var container = document.getElementById('typeStats');
    if (!items.childNodes.length) {
        container.replaceChildren(createElement('div', '', 'No entries'));
    } else {
        container.replaceChildren(items);
    }
}

// Recent Changes Functions
let recentChanges = [];
let currentDiffData = null;

async function loadRecentChanges() {
    try {
        recentChanges = await fetchJson('/api/sharedprefs/recent-changes');
        renderRecentChanges();
    } catch (error) {
        console.error('Error loading recent changes:', error);
        var failed = createElement('div', 'sp-recent-empty');
        failed.append(createElement('div', 'emoji', '❌'), document.createTextNode('Failed to load'));
        document.getElementById('recentChangesList').replaceChildren(failed);
    }
}

function renderRecentChanges() {
    var container = document.getElementById('recentChangesList');

    if (recentChanges.length === 0) {
        var empty = createElement('div', 'sp-recent-empty');
        empty.append(createElement('div', 'emoji', '✨'), document.createTextNode('No changes yet'));
        empty.appendChild(document.createElement('br'));
        empty.appendChild(createElement('small', '', 'Edits, additions & deletions will appear here'));
        container.replaceChildren(empty);
        return;
    }

    var items = document.createDocumentFragment();
    recentChanges.forEach(function(change, index) {
        var timeAgo = getTimeAgo(change.timestamp);
        var isDelete = change.changeType === 'delete';
        var isAdd = change.changeType === 'add';
        var oldVal = change.oldValue.length > 20 ? change.oldValue.substring(0, 20) + '...' : change.oldValue;
        var newVal = change.newValue.length > 20 ? change.newValue.substring(0, 20) + '...' : change.newValue;
        var typeLabel = isDelete ? '🗑️ Deleted' : (isAdd ? '➕ Added' : '✏️ Edited');
        var typeClass = ['delete', 'add', 'edit'].includes(change.changeType) ? change.changeType : 'edit';
        var item = createElement('div', 'sp-recent-item ' + typeClass);
        var header = createElement('div', 'sp-recent-item-header');
        header.append(createElement('span', 'sp-recent-item-type ' + typeClass, typeLabel), createElement('span', 'sp-recent-item-time', timeAgo));
        var key = createElement('div', 'sp-recent-item-key', change.key);
        key.title = 'Click to search';
        key.addEventListener('click', function() { searchForKey(change.key); });
        var file = createElement('div', 'sp-recent-item-file', '📁 ' + change.fileName);
        var values = createElement('div', 'sp-recent-item-values');
        function valueBox(value, shortValue, valueType) {
            var box = createElement('div', 'sp-recent-value-box');
            var text = createElement('span', valueType === 'old' ? 'sp-recent-old-value' : 'sp-recent-new-value', shortValue);
            text.title = value;
            box.appendChild(text);
            if (valueType !== 'old' || !isAdd) {
                var button = createButton('sp-recent-copy-btn', '📋', function(event) {
                    copyRecentValue(index, valueType, event);
                });
                button.title = 'Copy ' + valueType + ' value';
                box.appendChild(button);
            }
            return box;
        }
        values.append(valueBox(change.oldValue, oldVal, 'old'), createElement('span', 'sp-recent-arrow', '→'), valueBox(change.newValue, newVal, 'new'));
        var actions = createElement('div', 'sp-recent-actions');
        actions.appendChild(createButton('sp-recent-view-diff-btn', '🔍 View Diff & Actions', function(event) {
            openDiffModal(index, event);
        }));
        item.append(header, key, file, values, actions);
        items.appendChild(item);
    });
    container.replaceChildren(items);
}

function copyRecentValue(index, type, clickEvent) {
    var change = recentChanges[index];
    var value = type === 'old' ? change.oldValue : change.newValue;
    copyToClipboard(value);
    showToast((type === 'old' ? 'Old' : 'New') + ' value copied!', 'success');
    if (clickEvent) clickEvent.stopPropagation();
}

function openDiffModal(index, clickEvent) {
    var change = recentChanges[index];
    currentDiffData = change;

    // Populate metadata
    document.getElementById('diffModalSubtitle').textContent = change.key;
    document.getElementById('diffFileName').textContent = change.fileName;
    document.getElementById('diffKey').textContent = change.key;
    document.getElementById('diffValueType').textContent = change.valueType || 'String';
    document.getElementById('diffTimestamp').textContent = formatTimestamp(change.timestamp);

    var changeTypeLabel = change.changeType === 'delete' ? '🗑️ Deleted' : 
                          (change.changeType === 'add' ? '➕ Added' : '✏️ Edited');
    document.getElementById('diffChangeType').textContent = changeTypeLabel;

    // Populate values
    var oldValue = change.oldValue;
    var newValue = change.newValue;

    // Try to format as JSON if valid
    try {
        var parsedOld = JSON.parse(oldValue);
        oldValue = JSON.stringify(parsedOld, null, 2);
    } catch(e) {}

    try {
        var parsedNew = JSON.parse(newValue);
        newValue = JSON.stringify(parsedNew, null, 2);
    } catch(e) {}

    document.getElementById('diffOldValue').textContent = oldValue;
    document.getElementById('diffNewValue').textContent = newValue;
    document.getElementById('diffOldSize').textContent = change.oldValue.length + ' chars';
    document.getElementById('diffNewSize').textContent = change.newValue.length + ' chars';

    // Show/hide buttons based on change type
    var isDeleted = change.changeType === 'delete';
    var isAdded = change.changeType === 'add';

    // Apply new button - disabled for deleted keys
    document.getElementById('applyNewBtn').disabled = isDeleted;
    document.getElementById('applyNewBtn').title = isDeleted ? 'Cannot apply - key was deleted' : 'Apply this value';

    // Restore old button - disabled for added keys (no old value to restore)
    document.getElementById('restoreOldBtn').disabled = isAdded;
    document.getElementById('restoreOldBtn').title = isAdded ? 'Cannot restore - this was a new key' : 'Restore old value';

    document.getElementById('diffModal').style.display = 'block';
    document.body.style.overflow = 'hidden';
    if (clickEvent) clickEvent.stopPropagation();
}

function closeDiffModal() {
    document.getElementById('diffModal').style.display = 'none';
    document.body.style.overflow = 'auto';
    currentDiffData = null;
}

function copyDiffValue(type) {
    if (!currentDiffData) return;
    var value = type === 'old' ? currentDiffData.oldValue : currentDiffData.newValue;
    copyToClipboard(value);
    showToast((type === 'old' ? 'Old' : 'New') + ' value copied!', 'success');
}

async function applyDiffValue(type) {
    if (!currentDiffData) return;

    var value = type === 'old' ? currentDiffData.oldValue : currentDiffData.newValue;
    var actionText = type === 'old' ? 'Restore old value' : 'Apply new value';

    if (!confirm(actionText + '?\n\nThis will update the SharedPreference and be tracked in Recent Changes.')) {
        return;
    }

    try {
        var formData = new URLSearchParams();
        formData.append('fileName', currentDiffData.fileName);
        formData.append('key', currentDiffData.key);
        formData.append('value', value);

        var result = await fetchJson('/api/sharedprefs/update', {
            method: 'POST',
            headers: { 'Content-Type': 'application/x-www-form-urlencoded' },
            body: formData
        });

        if (result.success) {
            closeDiffModal();
            loadPreferences();
            showToast((type === 'old' ? 'Old value restored!' : 'New value applied!'), 'success');
        } else {
            showToast('Failed to update preference', 'error');
        }
    } catch (error) {
        showToast('Error: ' + error.message, 'error');
    }
}

function formatTimestamp(timestamp) {
    var date = new Date(timestamp);
    return date.toLocaleDateString() + ' ' + date.toLocaleTimeString();
}

function getTimeAgo(timestamp) {
    var now = Date.now();
    var diff = now - timestamp;

    var seconds = Math.floor(diff / 1000);
    var minutes = Math.floor(seconds / 60);
    var hours = Math.floor(minutes / 60);
    var days = Math.floor(hours / 24);

    if (days > 0) return days + 'd ago';
    if (hours > 0) return hours + 'h ago';
    if (minutes > 0) return minutes + 'm ago';
    return 'Just now';
}

function searchForKey(key) {
    document.getElementById('searchInput').value = key;
    filterPreferences();
}

async function clearRecentChanges() {
    if (!confirm('Clear all recent changes history?')) return;

    try {
        var result = await fetchJson('/api/sharedprefs/clear-recent-changes', {
            method: 'POST'
        });

        if (result.success) {
            recentChanges = [];
            renderRecentChanges();
            showToast('History cleared!', 'success');
        } else {
            showToast('Failed to clear history', 'error');
        }
    } catch (error) {
        showToast('Error clearing history: ' + error.message, 'error');
    }
}

// Add New Key Functions
let keyExistsCheckTimer = null;

function openAddKeyModal() {
    // Populate file dropdown
    var fileSelect = document.getElementById('addKeyFile');
    var files = Object.keys(fileCounts).sort();

    var options = document.createDocumentFragment();
    var placeholder = createElement('option', '', '-- Select a file --');
    placeholder.value = '';
    options.appendChild(placeholder);
    var newFileOption = createElement('option', '', '➕ Create new file...');
    newFileOption.value = '__new__';
    options.appendChild(newFileOption);
    files.forEach(function(file) {
        var option = createElement('option', '', file);
        option.value = file;
        option.selected = currentSelectedFile !== 'all' && currentSelectedFile === file;
        options.appendChild(option);
    });
    fileSelect.replaceChildren(options);

    // Reset form
    document.getElementById('addKeyName').value = '';
    document.getElementById('addKeyValue').value = '';
    document.getElementById('addKeyType').value = 'String';
    document.getElementById('addKeyBooleanValue').value = 'true';
    document.getElementById('keyExistsWarning').classList.remove('visible');
    document.getElementById('addKeyNameError').classList.remove('visible');
    document.getElementById('addKeyValueError').classList.remove('visible');
    document.getElementById('booleanValueGroup').style.display = 'none';
    document.getElementById('valueInputGroup').style.display = 'block';
    updateValueHint('String');

    document.getElementById('addKeyModal').style.display = 'block';
    document.body.style.overflow = 'hidden';

    // Focus on file select or key name
    if (currentSelectedFile !== 'all') {
        document.getElementById('addKeyName').focus();
    } else {
        fileSelect.focus();
    }
}

function closeAddKeyModal() {
    document.getElementById('addKeyModal').style.display = 'none';
    document.body.style.overflow = 'auto';
}

function onAddKeyFileChange() {
    var fileSelect = document.getElementById('addKeyFile');
    if (fileSelect.value === '__new__') {
        var newFileName = prompt('Enter new file name (without .xml extension):');
        if (newFileName && newFileName.trim()) {
            newFileName = newFileName.trim().replace(/\.xml$/i, '');
            // Add the new option and select it
            var newOption = document.createElement('option');
            newOption.value = newFileName;
            newOption.textContent = newFileName + ' (new)';
            fileSelect.insertBefore(newOption, fileSelect.options[2]);
            fileSelect.value = newFileName;
        } else {
            fileSelect.value = '';
        }
    }
    validateAddKeyForm();
}

function onAddKeyTypeChange() {
    var type = document.getElementById('addKeyType').value;
    var booleanGroup = document.getElementById('booleanValueGroup');
    var valueGroup = document.getElementById('valueInputGroup');

    if (type === 'Boolean') {
        booleanGroup.style.display = 'block';
        valueGroup.style.display = 'none';
    } else {
        booleanGroup.style.display = 'none';
        valueGroup.style.display = 'block';
    }

    updateValueHint(type);
    validateAddKeyForm();
}

function updateValueHint(type) {
    var hint = document.getElementById('valueHint');
    switch(type) {
        case 'String':
            hint.textContent = 'Enter any text value';
            break;
        case 'Int':
            hint.textContent = 'Enter a whole number (e.g., 42, -10)';
            break;
        case 'Long':
            hint.textContent = 'Enter a large whole number (e.g., 1234567890123)';
            break;
        case 'Float':
            hint.textContent = 'Enter a decimal number (e.g., 3.14, -0.5)';
            break;
        case 'StringSet':
            hint.textContent = 'Enter comma-separated values or JSON array (e.g., a,b,c or ["a","b","c"])';
            break;
        default:
            hint.textContent = 'Enter the value for this preference';
    }
}

async function validateAddKeyForm() {
    var fileName = document.getElementById('addKeyFile').value;
    var keyName = document.getElementById('addKeyName').value.trim();
    var keyType = document.getElementById('addKeyType').value;
    var value = keyType === 'Boolean' 
        ? document.getElementById('addKeyBooleanValue').value 
        : document.getElementById('addKeyValue').value;

    var isValid = true;

    // Reset errors
    document.getElementById('addKeyNameError').classList.remove('visible');
    document.getElementById('addKeyValueError').classList.remove('visible');
    document.getElementById('keyExistsWarning').classList.remove('visible');
    document.getElementById('addKeyName').classList.remove('error');
    document.getElementById('addKeyValue').classList.remove('error');

    // Validate key name
    if (keyName && fileName && fileName !== '__new__') {
        // Debounce the key exists check
        if (keyExistsCheckTimer) {
            clearTimeout(keyExistsCheckTimer);
        }
        keyExistsCheckTimer = setTimeout(async function() {
            try {
                var result = await fetchJson('/api/sharedprefs/key-exists?fileName=' + encodeURIComponent(fileName) + '&key=' + encodeURIComponent(keyName));
                if (result.exists) {
                    document.getElementById('keyExistsWarning').classList.add('visible');
                    document.getElementById('addKeyName').classList.add('error');
                }
            } catch(e) { console.error('Could not check whether preference key exists:', e); }
        }, 300);
    }

    // Validate value based on type
    if (keyType !== 'Boolean' && value) {
        var valueError = document.getElementById('addKeyValueError');
        switch(keyType) {
            case 'Int':
                if (!/^-?\d+$/.test(value) || parseInt(value) > 2147483647 || parseInt(value) < -2147483648) {
                    valueError.textContent = 'Please enter a valid integer (-2147483648 to 2147483647)';
                    valueError.classList.add('visible');
                    document.getElementById('addKeyValue').classList.add('error');
                    isValid = false;
                }
                break;
            case 'Long':
                if (!/^-?\d+$/.test(value)) {
                    valueError.textContent = 'Please enter a valid long integer';
                    valueError.classList.add('visible');
                    document.getElementById('addKeyValue').classList.add('error');
                    isValid = false;
                }
                break;
            case 'Float':
                if (isNaN(parseFloat(value))) {
                    valueError.textContent = 'Please enter a valid decimal number';
                    valueError.classList.add('visible');
                    document.getElementById('addKeyValue').classList.add('error');
                    isValid = false;
                }
                break;
        }
    }

    return isValid;
}

async function submitAddKey() {
    var fileName = document.getElementById('addKeyFile').value;
    var keyName = document.getElementById('addKeyName').value.trim();
    var keyType = document.getElementById('addKeyType').value;
    var value = keyType === 'Boolean' 
        ? document.getElementById('addKeyBooleanValue').value 
        : document.getElementById('addKeyValue').value;

    // Validate required fields
    if (!fileName || fileName === '__new__') {
        showToast('Please select a file', 'error');
        document.getElementById('addKeyFile').focus();
        return;
    }

    if (!keyName) {
        document.getElementById('addKeyNameError').textContent = 'Key name is required';
        document.getElementById('addKeyNameError').classList.add('visible');
        document.getElementById('addKeyName').classList.add('error');
        document.getElementById('addKeyName').focus();
        return;
    }

    if (keyType !== 'Boolean' && !value && keyType !== 'String') {
        document.getElementById('addKeyValueError').textContent = 'Value is required for ' + keyType + ' type';
        document.getElementById('addKeyValueError').classList.add('visible');
        document.getElementById('addKeyValue').classList.add('error');
        document.getElementById('addKeyValue').focus();
        return;
    }

    // Validate form
    if (!await validateAddKeyForm()) {
        return;
    }

    // Check if key exists
    try {
        var checkResult = await fetchJson('/api/sharedprefs/key-exists?fileName=' + encodeURIComponent(fileName) + '&key=' + encodeURIComponent(keyName));
        if (checkResult.exists) {
            showToast('Key already exists! Use edit instead.', 'error');
            return;
        }
    } catch(e) {
        showToast('Could not verify key: ' + e.message, 'error');
        return;
    }

    // Submit the new key
    try {
        var formData = new URLSearchParams();
        formData.append('fileName', fileName);
        formData.append('key', keyName);
        formData.append('value', value);
        formData.append('valueType', keyType);

        var result = await fetchJson('/api/sharedprefs/add', {
            method: 'POST',
            headers: { 'Content-Type': 'application/x-www-form-urlencoded' },
            body: formData
        });

        if (result.success) {
            closeAddKeyModal();
            loadPreferences();
            showToast('Key "' + keyName + '" added successfully!', 'success');
        } else {
            showToast(result.error || 'Failed to add key', 'error');
        }
    } catch (error) {
        showToast('Error: ' + error.message, 'error');
    }
}

// Debounced file search
function debouncedFileSearch() {
    if (fileSearchDebounceTimer) {
        clearTimeout(fileSearchDebounceTimer);
    }
    fileSearchDebounceTimer = setTimeout(function() {
        filterFileList();
    }, 200);
}

// Filter file list
function filterFileList() {
    renderFileList();
}

// Select file
function selectFile(file) {
    currentSelectedFile = file;
    renderFileList();
    filterPreferences();
}

// Filter by type
function filterByType(type) {
    document.getElementById('typeFilter').value = type;
    filterPreferences();
}

// Filter preferences
function filterPreferences() {
    var searchQuery = document.getElementById('searchInput').value.toLowerCase();
    var typeFilter = document.getElementById('typeFilter').value;
    var sortBy = document.getElementById('sortBy').value;

    // Reset pagination
    currentPage = 0;
    displayedCount = 0;

    // Use requestAnimationFrame to avoid blocking UI
    requestAnimationFrame(function() {
        // Pre-calculate search terms for faster matching
        var searchTerms = searchQuery ? searchQuery.split(' ').filter(function(t) { return t.length > 0; }) : [];

        filteredPreferences = allPreferences.filter(function(pref) {
            var matchesFile = currentSelectedFile === 'all' || pref.fileName === currentSelectedFile;
            if (!matchesFile) return false;

            var matchesType = typeFilter === 'all' || pref.type === typeFilter;
            if (!matchesType) return false;

            if (searchTerms.length === 0) return true;

            // Cache lowercase values for repeated searches
            var keyLower = pref._keyLower || (pref._keyLower = pref.key.toLowerCase());
            var valueLower = pref._valueLower || (pref._valueLower = pref.value.toLowerCase());

            // All search terms must match
            return searchTerms.every(function(term) {
                return keyLower.indexOf(term) !== -1 || valueLower.indexOf(term) !== -1;
            });
        });

        // Sort
        filteredPreferences.sort(function(a, b) {
            if (sortBy === 'key') return a.key.localeCompare(b.key);
            if (sortBy === 'file') return a.fileName.localeCompare(b.fileName);
            if (sortBy === 'type') return a.type.localeCompare(b.type);
            if (sortBy === 'size') return b.value.length - a.value.length;
            return 0;
        });

        // Update counts
        document.getElementById('showingCount').textContent = filteredPreferences.length;
        document.getElementById('totalCount').textContent = allPreferences.length;
        document.getElementById('statFiltered').textContent = filteredPreferences.length;

        // Show/hide clear button
        var hasFilters = searchQuery || typeFilter !== 'all' || currentSelectedFile !== 'all';
        document.getElementById('clearFiltersBtn').style.display = hasFilters ? 'inline' : 'none';

        renderPreferences();
    });
}

// Render preferences with pagination
function renderPreferences() {
    var container = document.getElementById('prefsContainer');

    if (filteredPreferences.length === 0) {
        showEmptyState(container, 'No Results', 'Try adjusting your search or filters', '🔍');
        return;
    }

    // Calculate items to show
    var startIndex = 0;
    var endIndex = Math.min(PAGE_SIZE, filteredPreferences.length);
    displayedCount = endIndex;

    var content = buildPreferenceCards(startIndex, endIndex);

    // Add load more button if there are more items
    if (displayedCount < filteredPreferences.length) {
        content.appendChild(createLoadMoreContainer());
    }
    container.replaceChildren(content);
}

function createLoadMoreContainer() {
    var remaining = filteredPreferences.length - displayedCount;
    var container = createElement('div', 'sp-load-more-container');
    container.id = 'loadMoreContainer';
    container.append(
        createButton('sp-btn sp-load-more-btn', '📥 Load More (' + remaining + ' remaining)', loadMorePreferences),
        createElement('div', 'sp-load-more-info', 'Showing ' + displayedCount + ' of ' + filteredPreferences.length + ' results')
    );
    return container;
}

function buildPreferenceCards(startIndex, endIndex) {
    var cards = document.createDocumentFragment();
    for (var i = startIndex; i < endIndex; i++) {
        var pref = filteredPreferences[i];
        var isLongValue = pref.value.length > 100;
        var displayValue = isLongValue ? pref.value.substring(0, 100) + '...' : pref.value;
        var typeClass = ['string', 'int', 'long', 'float', 'boolean', 'stringset'].includes(pref.type.toLowerCase())
            ? pref.type.toLowerCase()
            : 'string';
        var card = createElement('div', 'sp-pref-card');
        var header = createElement('div', 'sp-pref-header');
        header.append(
            createElement('div', 'sp-pref-file', '📁 ' + pref.fileName),
            createElement('span', 'sp-type-badge ' + typeClass, pref.type)
        );
        var value = createElement('div', 'sp-pref-value' + (isLongValue ? ' collapsed' : ''), displayValue);
        value.id = 'value-' + i;
        card.append(header, createElement('div', 'sp-pref-key', pref.key), value);
        if (isLongValue) {
            card.appendChild(createButton('sp-expand-btn', '▼ Show more', function(index) {
                return function() { toggleExpand(index); };
            }(i)));
        }
        var actions = createElement('div', 'sp-pref-actions');
        var editButton = createButton('sp-btn sp-btn-sm primary', '✏️ Edit', function(index) { return function() { openEditModal(index); }; }(i));
        if (pref.type.toLowerCase() === 'stringset') {
            editButton.disabled = true;
            editButton.title = 'StringSet editing is not supported';
        }
        actions.append(
            createButton('sp-btn sp-btn-sm', '📋 Copy Key', function(index) { return function() { copyKey(index); }; }(i)),
            createButton('sp-btn sp-btn-sm', '📄 Copy Value', function(index) { return function() { copyValue(index); }; }(i)),
            editButton,
            createButton('sp-btn sp-btn-sm danger', '🗑️', function(index) { return function() { openDeleteModal(index); }; }(i))
        );
        card.appendChild(actions);
        cards.appendChild(card);
    }
    return cards;
}

// Load more preferences
function loadMorePreferences() {
    var startIndex = displayedCount;
    var endIndex = Math.min(displayedCount + PAGE_SIZE, filteredPreferences.length);

    var newCards = buildPreferenceCards(startIndex, endIndex);
    displayedCount = endIndex;

    // Remove old load more container
    var loadMoreContainer = document.getElementById('loadMoreContainer');
    if (loadMoreContainer) {
        loadMoreContainer.remove();
    }

    var container = document.getElementById('prefsContainer');
    container.appendChild(newCards);

    if (displayedCount < filteredPreferences.length) {
        container.appendChild(createLoadMoreContainer());
    }
}

// Toggle expand
function toggleExpand(index) {
    var valueEl = document.getElementById('value-' + index);
    var btn = valueEl.nextElementSibling;

    if (valueEl.classList.contains('collapsed')) {
        valueEl.classList.remove('collapsed');
        btn.textContent = '▲ Show less';
    } else {
        valueEl.classList.add('collapsed');
        btn.textContent = '▼ Show more';
    }
}

// Copy functions
function copyKey(index) {
    copyToClipboard(filteredPreferences[index].key);
    showToast('Key copied!', 'success');
}

function copyValue(index) {
    copyToClipboard(filteredPreferences[index].value);
    showToast('Value copied!', 'success');
}

function copyModalValue() {
    copyToClipboard(document.getElementById('modalTextarea').value);
    showToast('Value copied!', 'success');
}

function copyToClipboard(text) {
    if (navigator.clipboard && navigator.clipboard.writeText) {
        navigator.clipboard.writeText(text);
    } else {
        var textArea = document.createElement('textarea');
        textArea.value = text;
        textArea.style.position = 'fixed';
        textArea.style.left = '-999999px';
        document.body.appendChild(textArea);
        textArea.focus();
        textArea.select();
        document.execCommand('copy');
        document.body.removeChild(textArea);
    }
}

// Clear filters
function clearFilters() {
    document.getElementById('searchInput').value = '';
    document.getElementById('typeFilter').value = 'all';
    currentSelectedFile = 'all';
    renderFileList();
    filterPreferences();
}

// Edit Modal
function openEditModal(index) {
    var pref = filteredPreferences[index];
    currentEditData = pref;

    document.getElementById('modalTitle').textContent = 'Edit Preference';
    document.getElementById('modalSubtitle').textContent = pref.key;
    document.getElementById('modalFile').textContent = pref.fileName;
    document.getElementById('modalType').textContent = pref.type;
    document.getElementById('modalSize').textContent = pref.value.length + ' chars';
    document.getElementById('modalTextarea').value = pref.value;

    // Show/hide JSON buttons
    var isJson = isValidJson(pref.value);
    document.getElementById('beautifyBtn').style.display = isJson ? 'inline-flex' : 'none';
    document.getElementById('minifyBtn').style.display = isJson ? 'inline-flex' : 'none';

    document.getElementById('editModal').style.display = 'block';
    document.body.style.overflow = 'hidden';
    document.getElementById('modalTextarea').focus();
}

function closeEditModal() {
    document.getElementById('editModal').style.display = 'none';
    document.body.style.overflow = 'auto';
    currentEditData = null;
}

function isValidJson(str) {
    try {
        JSON.parse(str);
        return true;
    } catch (e) {
        return false;
    }
}

function beautifyJson() {
    var textarea = document.getElementById('modalTextarea');
    try {
        var parsed = JSON.parse(textarea.value);
        textarea.value = JSON.stringify(parsed, null, 2);
        showToast('JSON formatted!', 'success');
    } catch (e) {
        showToast('Invalid JSON', 'error');
    }
}

function minifyJson() {
    var textarea = document.getElementById('modalTextarea');
    try {
        var parsed = JSON.parse(textarea.value);
        textarea.value = JSON.stringify(parsed);
        showToast('JSON minified!', 'success');
    } catch (e) {
        showToast('Invalid JSON', 'error');
    }
}

async function saveFromModal() {
    if (!currentEditData) return;

    var newValue = document.getElementById('modalTextarea').value;

    try {
        var formData = new URLSearchParams();
        formData.append('fileName', currentEditData.fileName);
        formData.append('key', currentEditData.key);
        formData.append('value', newValue);

        var result = await fetchJson('/api/sharedprefs/update', {
            method: 'POST',
            headers: { 'Content-Type': 'application/x-www-form-urlencoded' },
            body: formData
        });

        if (result.success) {
            closeEditModal();
            loadPreferences();
            showToast('Preference updated!', 'success');
        } else {
            showToast('Failed to update', 'error');
        }
    } catch (error) {
        showToast('Error: ' + error.message, 'error');
    }
}

// Delete Modal
function openDeleteModal(index) {
    var pref = filteredPreferences[index];
    pendingDeleteData = pref;

    document.getElementById('deleteKey').textContent = pref.key;
    document.getElementById('deleteModal').style.display = 'block';
    document.body.style.overflow = 'hidden';
}

function closeDeleteModal() {
    document.getElementById('deleteModal').style.display = 'none';
    document.body.style.overflow = 'auto';
    pendingDeleteData = null;
}

async function confirmDelete() {
    if (!pendingDeleteData) return;

    try {
        var formData = new URLSearchParams();
        formData.append('fileName', pendingDeleteData.fileName);
        formData.append('key', pendingDeleteData.key);

        var result = await fetchJson('/api/sharedprefs/delete', {
            method: 'POST',
            headers: { 'Content-Type': 'application/x-www-form-urlencoded' },
            body: formData
        });

        if (result.success) {
            closeDeleteModal();
            loadPreferences();
            showToast('Preference deleted!', 'success');
        } else {
            showToast('Failed to delete', 'error');
        }
    } catch (error) {
        showToast('Error: ' + error.message, 'error');
    }
}

// Export
function exportAllPreferences() {
    var dataToExport = currentSelectedFile === 'all' 
        ? allPreferences 
        : allPreferences.filter(function(p) { return p.fileName === currentSelectedFile; });

    var blob = new Blob([JSON.stringify(dataToExport, null, 2)], { type: 'application/json' });
    var url = URL.createObjectURL(blob);
    var a = document.createElement('a');
    a.href = url;
    a.download = 'shared_preferences_' + new Date().toISOString().slice(0, 10) + '.json';
    a.click();
    URL.revokeObjectURL(url);
    showToast('Exported ' + dataToExport.length + ' preferences!', 'success');
}

// Toast
function showToast(message, type) {
    type = type || 'info';
    var existing = document.querySelector('.sp-toast');
    if (existing) existing.remove();

    var toast = document.createElement('div');
    toast.className = 'sp-toast ' + type;
    toast.textContent = (type === 'success' ? '✓' : type === 'error' ? '✗' : 'ℹ') + ' ' + message;
    document.body.appendChild(toast);

    setTimeout(function() {
        toast.style.opacity = '0';
        toast.style.transform = 'translateX(100%)';
        toast.style.transition = 'all 0.3s ease';
        setTimeout(function() { toast.remove(); }, 300);
    }, 3000);
}

// Keyboard shortcuts
document.addEventListener('keydown', function(e) {
    var editModal = document.getElementById('editModal');
    var deleteModal = document.getElementById('deleteModal');
    var diffModal = document.getElementById('diffModal');
    var addKeyModal = document.getElementById('addKeyModal');

    if (editModal.style.display === 'block') {
        if (e.key === 'Escape') {
            closeEditModal();
        }
        if ((e.ctrlKey || e.metaKey) && e.key === 's') {
            e.preventDefault();
            saveFromModal();
        }
        if ((e.ctrlKey || e.metaKey) && e.key === 'b') {
            e.preventDefault();
            if (document.getElementById('beautifyBtn').style.display !== 'none') {
                beautifyJson();
            }
        }
    }

    if (deleteModal.style.display === 'block') {
        if (e.key === 'Escape') {
            closeDeleteModal();
        }
        if (e.key === 'Enter') {
            confirmDelete();
        }
    }

    if (diffModal.style.display === 'block') {
        if (e.key === 'Escape') {
            closeDiffModal();
        }
    }

    if (addKeyModal.style.display === 'block') {
        if (e.key === 'Escape') {
            closeAddKeyModal();
        }
        if ((e.ctrlKey || e.metaKey) && e.key === 'Enter') {
            e.preventDefault();
            submitAddKey();
        }
    }

    // Global shortcut: Ctrl+F to focus search, Ctrl+N to add new key
    if ((e.ctrlKey || e.metaKey) && e.key === 'f') {
        if (editModal.style.display !== 'block' && deleteModal.style.display !== 'block' && diffModal.style.display !== 'block' && addKeyModal.style.display !== 'block') {
            e.preventDefault();
            document.getElementById('searchInput').focus();
        }
    }

    if ((e.ctrlKey || e.metaKey) && e.key === 'n') {
        if (editModal.style.display !== 'block' && deleteModal.style.display !== 'block' && diffModal.style.display !== 'block' && addKeyModal.style.display !== 'block') {
            e.preventDefault();
            openAddKeyModal();
        }
    }
});

// Infinite scroll - auto load more when near bottom
var isLoadingMore = false;
var scrollDebounceTimer = null;

window.addEventListener('scroll', function() {
    if (scrollDebounceTimer) {
        clearTimeout(scrollDebounceTimer);
    }

    scrollDebounceTimer = setTimeout(function() {
        if (isLoadingMore) return;
        if (displayedCount >= filteredPreferences.length) return;

        var scrollPosition = window.innerHeight + window.scrollY;
        var documentHeight = document.documentElement.scrollHeight;

        // Load more when within 500px of bottom
        if (documentHeight - scrollPosition < 500) {
            isLoadingMore = true;
            loadMorePreferences();
            isLoadingMore = false;
        }
    }, 100);
});

document.getElementById('addKeyBtn').addEventListener('click', openAddKeyModal);
document.getElementById('refreshBtn').addEventListener('click', loadPreferences);
document.getElementById('exportBtn').addEventListener('click', exportAllPreferences);
document.getElementById('clearRecentBtn').addEventListener('click', clearRecentChanges);
document.getElementById('fileSearch').addEventListener('input', debouncedFileSearch);
document.getElementById('searchInput').addEventListener('input', debouncedSearch);
document.getElementById('typeFilter').addEventListener('change', filterPreferences);
document.getElementById('sortBy').addEventListener('change', filterPreferences);
document.getElementById('clearFiltersBtn').addEventListener('click', clearFilters);
document.getElementById('beautifyBtn').addEventListener('click', beautifyJson);
document.getElementById('minifyBtn').addEventListener('click', minifyJson);
document.getElementById('copyModalBtn').addEventListener('click', copyModalValue);
document.getElementById('saveBtn').addEventListener('click', saveFromModal);
document.getElementById('confirmDeleteBtn').addEventListener('click', confirmDelete);
document.getElementById('copyOldDiffBtn').addEventListener('click', function() { copyDiffValue('old'); });
document.getElementById('restoreOldBtn').addEventListener('click', function() { applyDiffValue('old'); });
document.getElementById('copyNewDiffBtn').addEventListener('click', function() { copyDiffValue('new'); });
document.getElementById('applyNewBtn').addEventListener('click', function() { applyDiffValue('new'); });
document.getElementById('addKeyFile').addEventListener('change', onAddKeyFileChange);
document.getElementById('addKeyName').addEventListener('input', validateAddKeyForm);
document.getElementById('addKeyType').addEventListener('change', onAddKeyTypeChange);
document.getElementById('addKeyValue').addEventListener('input', validateAddKeyForm);
document.getElementById('addKeyBooleanValue').addEventListener('change', validateAddKeyForm);
document.getElementById('addKeySubmitBtn').addEventListener('click', submitAddKey);
document.querySelectorAll('[data-close-modal]').forEach(function(button) {
    button.addEventListener('click', function() {
        var closeHandlers = {
            editModal: closeEditModal,
            deleteModal: closeDeleteModal,
            diffModal: closeDiffModal,
            addKeyModal: closeAddKeyModal
        };
        closeHandlers[button.dataset.closeModal]();
    });
});
['editModal', 'deleteModal', 'diffModal', 'addKeyModal'].forEach(function(id) {
    document.getElementById(id).addEventListener('click', function(clickEvent) {
        if (clickEvent.target !== clickEvent.currentTarget) return;
        if (id === 'editModal') closeEditModal();
        else if (id === 'deleteModal') closeDeleteModal();
        else if (id === 'diffModal') closeDiffModal();
        else closeAddKeyModal();
    });
});

loadPreferences();
