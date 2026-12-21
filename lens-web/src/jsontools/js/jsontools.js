document.getElementById('btnValidate').addEventListener('click', validateJson);
document.getElementById('btnBeautify').addEventListener('click', beautifyJson);
document.getElementById('btnMinify').addEventListener('click', minifyJson);
document.getElementById('btnClear').addEventListener('click', clearAll);
document.getElementById('btnCopyOutput').addEventListener('click', copyOutput);
document.getElementById('btnSearch').addEventListener('click', searchInJson);
document.getElementById('btnPrevMatch').addEventListener('click', goToPrevMatch);
document.getElementById('btnNextMatch').addEventListener('click', goToNextMatch);
document.getElementById('btnGoToLine').addEventListener('click', goToLine);

// Search on Enter key
document.getElementById('searchInput').addEventListener('keypress', function(e) {
    if (e.key === 'Enter') {
        searchInJson();
    }
});

// Go to line on Enter key
document.getElementById('lineNumberInput').addEventListener('keypress', function(e) {
    if (e.key === 'Enter') {
        goToLine();
    }
});

// Search state
let searchMatches = [];
let currentMatchIndex = -1;
let searchLocation = 'input'; // 'input' or 'output'

// Auto-validate on input
let validationTimeout = null;
document.getElementById('inputJson').addEventListener('input', function() {
    updateInputLineNumbers();

    if (validationTimeout) clearTimeout(validationTimeout);
    validationTimeout = setTimeout(() => {
        autoValidate();
    }, 500);
});

// Update line numbers on scroll
document.getElementById('inputJson').addEventListener('scroll', syncInputScroll);

// Initialize line numbers
updateInputLineNumbers();

function updateInputLineNumbers() {
    const inputElement = document.getElementById('inputJson');
    const lineNumbersDiv = document.getElementById('inputLineNumbers');
    const text = inputElement.value;
    const lines = text.split('\n');

    let lineNumbersHtml = '';
    for (let i = 1; i <= lines.length; i++) {
        lineNumbersHtml += '<div style="line-height: 19px;">' + i + '</div>';
    }
    lineNumbersDiv.innerHTML = lineNumbersHtml;
}

function syncInputScroll() {
    const inputElement = document.getElementById('inputJson');
    const lineNumbersDiv = document.getElementById('inputLineNumbers');

    // Sync vertical scroll using CSS transform
    const scrollTop = inputElement.scrollTop;
    lineNumbersDiv.style.transform = 'translateY(-' + scrollTop + 'px)';
}

function autoValidate() {
    const input = document.getElementById('inputJson').value.trim();
    if (!input) return;

    try {
        JSON.parse(input);
        updateStatus('✓ Valid JSON', 'success');
    } catch (e) {
        updateStatus('✗ Invalid JSON: ' + e.message, 'error');
    }
}

function validateJson() {
    const input = document.getElementById('inputJson').value.trim();
    const info = document.getElementById('jsonInfo');

    if (!input) {
        showToast('Please enter JSON to validate', 'warning');
        return;
    }

    try {
        const parsed = JSON.parse(input);

        // Show success
        updateStatus('✓ Valid JSON', 'success');

        // Show JSON info
        const stats = getJsonStats(parsed, input);
        info.style.display = 'block';
        info.innerHTML = '<div style="display: grid; grid-template-columns: repeat(auto-fit, minmax(200px, 1fr)); gap: 15px;">' +
            '<div class="stat-item"><div>Type</div><div class="stat-value">' + stats.type + '</div></div>' +
            '<div class="stat-item"><div>Keys</div><div class="stat-value">' + stats.keys + '</div></div>' +
            '<div class="stat-item"><div>Size</div><div class="stat-value">' + stats.size + '</div></div>' +
            '<div class="stat-item"><div>Lines</div><div class="stat-value">' + stats.lines + '</div></div>' +
            '</div>';

        // Show beautified version
        const beautified = JSON.stringify(parsed, null, 2);
        renderOutputWithLineNumbers(beautified);

        showToast('✓ JSON is valid!', 'success');

    } catch (e) {
        updateStatus('✗ Invalid JSON: ' + e.message, 'error');
        renderOutputError('Error: ' + e.message + '\n\nPlease check your JSON syntax.');
        info.style.display = 'none';
        showToast('✗ Invalid JSON', 'error');
    }
}

function beautifyJson() {
    const inputElement = document.getElementById('inputJson');
    const input = inputElement.value.trim();

    if (!input) {
        showToast('Please enter JSON to beautify', 'warning');
        return;
    }

    try {
        const parsed = JSON.parse(input);
        const beautified = JSON.stringify(parsed, null, 2);

        // Update both input and output
        inputElement.value = beautified;
        updateInputLineNumbers();
        renderOutputWithLineNumbers(beautified);

        updateStatus('✓ JSON beautified successfully', 'success');
        showToast('✓ JSON beautified!', 'success');

    } catch (e) {
        updateStatus('✗ Invalid JSON: ' + e.message, 'error');
        renderOutputError('Error: ' + e.message);
        showToast('✗ Invalid JSON', 'error');
    }
}

function minifyJson() {
    const inputElement = document.getElementById('inputJson');
    const input = inputElement.value.trim();

    if (!input) {
        showToast('Please enter JSON to minify', 'warning');
        return;
    }

    try {
        const parsed = JSON.parse(input);
        const minified = JSON.stringify(parsed);

        // Update both input and output
        inputElement.value = minified;
        updateInputLineNumbers();
        renderOutputWithLineNumbers(minified);

        const originalSize = input.length;
        const minifiedSize = minified.length;
        const savings = ((originalSize - minifiedSize) / originalSize * 100).toFixed(1);

        updateStatus('✓ Minified: ' + originalSize + ' → ' + minifiedSize + ' bytes (' + savings + '% smaller)', 'success');
        showToast('✓ JSON minified!', 'success');

    } catch (e) {
        updateStatus('✗ Invalid JSON: ' + e.message, 'error');
        renderOutputError('Error: ' + e.message);
        showToast('✗ Invalid JSON', 'error');
    }
}

function clearAll() {
    document.getElementById('inputJson').value = '';
    document.getElementById('inputLineNumbers').innerHTML = '<div style="line-height: 19px;">1</div>';

    const outputTable = document.getElementById('outputTable');
    const placeholder = document.getElementById('outputPlaceholder');
    outputTable.style.display = 'none';
    outputTable.innerHTML = '';
    placeholder.style.display = 'block';
    placeholder.style.color = '#888';
    placeholder.textContent = 'Output will appear here...';
    document.getElementById('jsonInfo').style.display = 'none';
    updateStatus('Paste or type JSON in the left panel', 'info');
    clearSearch();
}

function renderOutputWithLineNumbers(content) {
    const outputTable = document.getElementById('outputTable');
    const placeholder = document.getElementById('outputPlaceholder');

    const lines = content.split(/\r?\n/);

    // Build table rows
    let tableHtml = '<tbody>';
    for (let i = 0; i < lines.length; i++) {
        const lineNum = i + 1;
        const lineText = lines[i];

        tableHtml += '<tr data-line="' + lineNum + '" class="output-line">';

        // Line number cell
        tableHtml += '<td style="background: #151515; color: #666; padding: 2px 10px; text-align: right; border-right: 1px solid #333; user-select: none; vertical-align: top; white-space: nowrap;">';
        tableHtml += lineNum;
        tableHtml += '</td>';

        // Content cell
        tableHtml += '<td style="color: #4CAF50; padding: 2px 10px; white-space: pre; vertical-align: top;">';
        tableHtml += escapeHtml(lineText || ' ');
        tableHtml += '</td>';

        tableHtml += '</tr>';
    }
    tableHtml += '</tbody>';

    outputTable.innerHTML = tableHtml;
    outputTable.style.display = 'table';
    placeholder.style.display = 'none';
}

function renderOutputError(errorMessage) {
    const outputTable = document.getElementById('outputTable');
    const placeholder = document.getElementById('outputPlaceholder');

    outputTable.style.display = 'none';
    placeholder.style.display = 'block';
    placeholder.style.color = '#f44336';
    placeholder.innerHTML = escapeHtml(errorMessage);
}

function goToLine() {
    const lineInput = document.getElementById('lineNumberInput');
    const lineNumber = parseInt(lineInput.value);

    if (!lineNumber || lineNumber < 1) {
        showToast('Please enter a valid line number', 'warning');
        return;
    }

    const targetLine = document.querySelector('tr[data-line="' + lineNumber + '"]');
    if (!targetLine) {
        showToast('Line ' + lineNumber + ' not found', 'warning');
        return;
    }

    // Scroll to line
    const container = document.getElementById('outputJsonContainer');
    const offsetTop = targetLine.offsetTop - 50;
    container.scrollTop = Math.max(0, offsetTop);

    // Highlight line temporarily
    targetLine.style.backgroundColor = '#FF9800';
    targetLine.style.transition = 'background-color 0.3s';

    setTimeout(() => {
        targetLine.style.backgroundColor = 'transparent';
    }, 1500);

    showToast('Jumped to line ' + lineNumber, 'success');
}

function searchInJson() {
    const searchText = document.getElementById('searchInput').value.trim();

    // Get selected search location
    searchLocation = document.querySelector('input[name="searchLocation"]:checked').value;

    clearSearch();

    if (!searchText) {
        showToast('Please enter search text', 'warning');
        return;
    }

    if (searchLocation === 'input') {
        searchInInput(searchText);
    } else {
        searchInOutput(searchText);
    }
}

function searchInInput(searchText) {
    const inputElement = document.getElementById('inputJson');
    const inputText = inputElement.value;

    if (!inputText) {
        showToast('No JSON in input to search', 'warning');
        return;
    }

    // Find all matches (case-insensitive)
    const searchLower = searchText.toLowerCase();
    const inputLower = inputText.toLowerCase();
    let index = 0;

    while ((index = inputLower.indexOf(searchLower, index)) !== -1) {
        searchMatches.push({
            start: index,
            end: index + searchText.length
        });
        index += searchText.length;
    }

    if (searchMatches.length === 0) {
        showToast('No matches found in input', 'warning');
        document.getElementById('searchCount').textContent = '0 matches';
        return;
    }

    currentMatchIndex = 0;
    highlightMatchesInInput();
    scrollToCurrentMatchInInput();

    document.getElementById('searchCount').textContent = (currentMatchIndex + 1) + ' / ' + searchMatches.length;
    showToast('Found ' + searchMatches.length + ' match(es) in input', 'success');
}

function searchInOutput(searchText) {
    const outputTable = document.getElementById('outputTable');
    const outputLines = outputTable.querySelectorAll('tr.output-line');

    if (outputLines.length === 0) {
        showToast('No output to search', 'warning');
        return;
    }

    const searchLower = searchText.toLowerCase();

    outputLines.forEach((line, lineIndex) => {
        const contentCell = line.querySelector('td:nth-child(2)');
        if (!contentCell) return;

        const lineText = contentCell.textContent;
        const lineLower = lineText.toLowerCase();
        let index = 0;

        while ((index = lineLower.indexOf(searchLower, index)) !== -1) {
            searchMatches.push({
                lineNumber: lineIndex + 1,
                start: index,
                end: index + searchText.length,
                lineElement: line,
                contentCell: contentCell,
                fullText: lineText
            });
            index += searchText.length;
        }
    });

    if (searchMatches.length === 0) {
        showToast('No matches found in output', 'warning');
        document.getElementById('searchCount').textContent = '0 matches';
        return;
    }

    currentMatchIndex = 0;
    highlightMatchesInOutput();
    scrollToCurrentMatchInOutput();

    document.getElementById('searchCount').textContent = (currentMatchIndex + 1) + ' / ' + searchMatches.length;
    showToast('Found ' + searchMatches.length + ' match(es) in output', 'success');
}

function goToNextMatch() {
    if (searchMatches.length === 0) {
        showToast('No search results', 'warning');
        return;
    }

    currentMatchIndex = (currentMatchIndex + 1) % searchMatches.length;

    if (searchLocation === 'input') {
        highlightMatchesInInput();
        scrollToCurrentMatchInInput();
    } else {
        highlightMatchesInOutput();
        scrollToCurrentMatchInOutput();
    }

    document.getElementById('searchCount').textContent = (currentMatchIndex + 1) + ' / ' + searchMatches.length;
}

function goToPrevMatch() {
    if (searchMatches.length === 0) {
        showToast('No search results', 'warning');
        return;
    }

    currentMatchIndex = (currentMatchIndex - 1 + searchMatches.length) % searchMatches.length;

    if (searchLocation === 'input') {
        highlightMatchesInInput();
        scrollToCurrentMatchInInput();
    } else {
        highlightMatchesInOutput();
        scrollToCurrentMatchInOutput();
    }

    document.getElementById('searchCount').textContent = (currentMatchIndex + 1) + ' / ' + searchMatches.length;
}

function highlightMatchesInInput() {
    const inputElement = document.getElementById('inputJson');
    const inputText = inputElement.value;

    // Create wrapper div for highlighting if not exists
    let wrapper = document.getElementById('inputJsonWrapper');
    if (!wrapper) {
        wrapper = document.createElement('div');
        wrapper.id = 'inputJsonWrapper';
        wrapper.style.cssText = 'position: relative; flex: 1; display: flex;';

        const parent = inputElement.parentElement;
        parent.insertBefore(wrapper, inputElement);
        wrapper.appendChild(inputElement);

        // Create highlight overlay
        const overlay = document.createElement('div');
        overlay.id = 'searchHighlightOverlay';
        overlay.style.cssText = `
            position: absolute;
            top: 0;
            left: 0;
            right: 0;
            bottom: 0;
            pointer-events: none;
            padding: 15px 10px;
            font-family: 'Courier New', monospace;
            font-size: 13px;
            line-height: 19px;
            white-space: pre-wrap;
            word-wrap: break-word;
            overflow: hidden;
            color: transparent;
        `;
        wrapper.appendChild(overlay);

        // Make textarea transparent background
        inputElement.style.position = 'relative';
        inputElement.style.background = 'transparent';
        inputElement.style.zIndex = '1';

        // Add background div
        const bg = document.createElement('div');
        bg.id = 'inputJsonBg';
        bg.style.cssText = `
            position: absolute;
            top: 0;
            left: 0;
            right: 0;
            bottom: 0;
            background: #1a1a1a;
            z-index: 0;
        `;
        wrapper.insertBefore(bg, inputElement);
    }

    // Build highlighted HTML
    const overlay = document.getElementById('searchHighlightOverlay');
    let highlightedHtml = '';
    let lastIndex = 0;

    searchMatches.forEach((match, idx) => {
        // Add text before match
        highlightedHtml += escapeHtml(inputText.substring(lastIndex, match.start));

        // Add highlighted match
        const bgColor = idx === currentMatchIndex ? '#FF9800' : '#FFD54F';
        const textColor = idx === currentMatchIndex ? '#000' : '#333';
        highlightedHtml += '<span style="background-color: ' + bgColor + '; color: ' + textColor + '; font-weight: bold;">' + 
                          escapeHtml(inputText.substring(match.start, match.end)) + '</span>';

        lastIndex = match.end;
    });

    // Add remaining text
    highlightedHtml += escapeHtml(inputText.substring(lastIndex));

    overlay.innerHTML = highlightedHtml;

    // Sync scroll with event listener (only add once)
    if (!inputElement.hasScrollListener) {
        inputElement.addEventListener('scroll', function() {
            overlay.scrollTop = inputElement.scrollTop;
            overlay.scrollLeft = inputElement.scrollLeft;
        });
        inputElement.hasScrollListener = true;
    }

    // Sync initial scroll position
    overlay.scrollTop = inputElement.scrollTop;
    overlay.scrollLeft = inputElement.scrollLeft;
}

function scrollToCurrentMatchInInput() {
    if (searchMatches.length === 0 || currentMatchIndex < 0) return;

    const inputElement = document.getElementById('inputJson');
    const match = searchMatches[currentMatchIndex];
    const text = inputElement.value;

    // Calculate line number and position
    const textBeforeMatch = text.substring(0, match.start);
    const lines = textBeforeMatch.split('\n');
    const lineNumber = lines.length - 1;

    // Estimate line height and scroll position
    const lineHeight = 18;
    const scrollTop = lineNumber * lineHeight - (inputElement.clientHeight / 2);

    inputElement.scrollTop = Math.max(0, scrollTop);

    // Also scroll the overlay
    const overlay = document.getElementById('searchHighlightOverlay');
    if (overlay) {
        overlay.scrollTop = inputElement.scrollTop;
    }
}

function highlightMatchesInOutput() {
    // Clear all previous highlights
    const allLines = document.querySelectorAll('tr.output-line');
    allLines.forEach(line => {
        line.style.backgroundColor = '';
        const contentCell = line.querySelector('td:nth-child(2)');
        if (contentCell) {
            // Restore original text
            const lineNum = parseInt(line.getAttribute('data-line'));
            const originalMatch = searchMatches.find(m => m.lineNumber === lineNum);
            if (originalMatch && originalMatch.fullText) {
                contentCell.innerHTML = escapeHtml(originalMatch.fullText);
            }
        }
    });

    // Group matches by line
    const matchesByLine = {};
    searchMatches.forEach((match, idx) => {
        if (!matchesByLine[match.lineNumber]) {
            matchesByLine[match.lineNumber] = [];
        }
        matchesByLine[match.lineNumber].push({ match, idx });
    });

    // Highlight each line with matches
    Object.keys(matchesByLine).forEach(lineNum => {
        const lineMatches = matchesByLine[lineNum];
        const firstMatch = lineMatches[0].match;
        const contentCell = firstMatch.contentCell;
        const text = firstMatch.fullText;

        let highlightedHtml = '';
        let lastIndex = 0;

        lineMatches.forEach(({ match, idx }) => {
            // Add text before match
            highlightedHtml += escapeHtml(text.substring(lastIndex, match.start));

            // Add highlighted match
            const bgColor = idx === currentMatchIndex ? '#FF9800' : '#FFD54F';
            const textColor = idx === currentMatchIndex ? '#000' : '#333';
            highlightedHtml += '<span style="background-color: ' + bgColor + '; color: ' + textColor + '; font-weight: bold;">' + 
                              escapeHtml(text.substring(match.start, match.end)) + '</span>';

            lastIndex = match.end;
        });

        // Add remaining text
        highlightedHtml += escapeHtml(text.substring(lastIndex));

        contentCell.innerHTML = highlightedHtml;
    });
}

function scrollToCurrentMatchInOutput() {
    if (searchMatches.length === 0 || currentMatchIndex < 0) return;

    const match = searchMatches[currentMatchIndex];
    const targetLine = match.lineElement;

    if (!targetLine) return;

    const container = document.getElementById('outputJsonContainer');
    const offsetTop = targetLine.offsetTop - (container.clientHeight / 2);
    container.scrollTop = Math.max(0, offsetTop);
}

function clearSearch() {
    searchMatches = [];
    currentMatchIndex = -1;
    document.getElementById('searchCount').textContent = '0 matches';

    // Remove highlight wrapper for input and restore normal structure
    const wrapper = document.getElementById('inputJsonWrapper');
    const inputElement = document.getElementById('inputJson');

    if (wrapper && inputElement) {
        const parent = wrapper.parentElement;

        // Restore original styles
        inputElement.style.position = '';
        inputElement.style.background = '#1a1a1a';
        inputElement.style.zIndex = '';

        // Move textarea back to original parent
        parent.insertBefore(inputElement, wrapper);

        // Remove wrapper
        parent.removeChild(wrapper);
    }

    // Clear highlights in output table
    const allLines = document.querySelectorAll('tr.output-line');
    allLines.forEach(line => {
        line.style.backgroundColor = '';
        const contentCell = line.querySelector('td:nth-child(2)');
        if (contentCell) {
            // Remove any span highlights
            const plainText = contentCell.textContent;
            contentCell.textContent = plainText;
        }
    });
}

function escapeHtml(text) {
    const div = document.createElement('div');
    div.textContent = text;
    return div.innerHTML;
}

function copyOutput() {
    const outputTable = document.getElementById('outputTable');
    const lines = outputTable.querySelectorAll('tr.output-line');

    if (lines.length === 0) {
        showToast('Nothing to copy', 'warning');
        return;
    }

    // Extract text from all lines
    const outputLines = [];
    lines.forEach((line) => {
        const contentCell = line.querySelector('td:nth-child(2)');
        if (contentCell) {
            outputLines.push(contentCell.textContent);
        }
    });

    if (outputLines.length === 0) {
        showToast('Nothing to copy', 'warning');
        return;
    }

    // Join with actual newline character
    const output = outputLines.join('\n');

    navigator.clipboard.writeText(output).then(() => {
        showToast('✓ Copied to clipboard!', 'success');
    }).catch(() => {
        showToast('✗ Failed to copy', 'error');
    });
}

function getJsonStats(parsed, original) {
    let type = Array.isArray(parsed) ? 'Array' : typeof parsed === 'object' ? 'Object' : typeof parsed;
    let keys = 0;

    if (Array.isArray(parsed)) {
        keys = parsed.length;
        type = 'Array[' + keys + ']';
    } else if (typeof parsed === 'object' && parsed !== null) {
        keys = Object.keys(parsed).length;
        type = 'Object{' + keys + '}';
    }

    const size = new Blob([original]).size;
    const sizeStr = size < 1024 ? size + ' B' : (size / 1024).toFixed(2) + ' KB';
    const lines = original.split('\n').length;

    return {
        type: type,
        keys: keys,
        size: sizeStr,
        lines: lines
    };
}

function updateStatus(message, type) {
    const statusBar = document.getElementById('statusBar');
    const colors = {
        success: '#4CAF50',
        error: '#f44336',
        warning: '#ff9800',
        info: '#888'
    };

    statusBar.textContent = message;
    statusBar.style.color = colors[type] || colors.info;
}

function showToast(msg, type = 'info') {
    const t = document.createElement('div');
    t.textContent = msg;
    const colors = { success: '#4CAF50', warning: '#ff9800', error: '#f44336', info: '#2196F3' };
    t.style.cssText = 'position: fixed; bottom: 20px; right: 20px; background: ' + colors[type] + '; color: white; padding: 12px 24px; border-radius: 5px; font-weight: bold; z-index: 10000; box-shadow: 0 2px 10px rgba(0,0,0,0.3);';
    document.body.appendChild(t);
    setTimeout(() => {
        t.style.opacity = '0';
        t.style.transition = 'opacity 0.3s';
        setTimeout(() => document.body.removeChild(t), 300);
    }, 2000);
}

// Sample JSON button
const sampleBtn = document.createElement('button');
sampleBtn.textContent = '📋 Load Sample';
sampleBtn.style.cssText = 'position: absolute; top: 20px; right: 20px; padding: 8px 16px; background: #FF9800; color: white; border: none; border-radius: 5px; cursor: pointer; font-size: 12px;';
sampleBtn.onclick = function() {
    const sample = {
        "name": "John Doe",
        "age": 30,
        "email": "john.doe@example.com",
        "address": {
            "street": "123 Main St",
            "city": "New York",
            "zip": "10001"
        },
        "phones": [
            "+1-555-1234",
            "+1-555-5678"
        ],
        "active": true,
        "balance": 1234.56
    };
    document.getElementById('inputJson').value = JSON.stringify(sample, null, 2);
    beautifyJson();
};
document.querySelector('h1').parentElement.style.position = 'relative';
document.querySelector('h1').parentElement.appendChild(sampleBtn);
