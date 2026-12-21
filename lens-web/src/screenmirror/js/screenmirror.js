// State variables
let latestScreenshotUrl = null;
let deviceMetadata = null;
let gridCanvas = null;
let gridEnabled = true;
let verticalLinesEnabled = true;
let horizontalLinesEnabled = true;
let verticalSpacing = 16;
let horizontalSpacing = 16;
let gridColor = 'rgba(255, 0, 0, 0.6)';
let gridOffset = { x: 0, y: 0 };
let isDragging = false;
let dragStart = { x: 0, y: 0 };

// Color picker state
let colorPickerEnabled = false;
let colorPickerCanvas = null;
let screenshotImage = null;
let magnifierCtx = null;

// Scaling state
let displayScale = 1;
let actualWidth = 0;
let actualHeight = 0;
let currentZoom = 'fit';

// Fetch device metadata
async function fetchDeviceMetadata() {
    try {
        const response = await fetch('/api/screen/metadata');
        if (response.ok) {
            deviceMetadata = await response.json();
            console.log('Device metadata:', deviceMetadata);
            return true;
        }
    } catch (error) {
        console.error('Failed to fetch device metadata:', error);
    }
    return false;
}

// Calculate display dimensions based on zoom level
function getDisplayDimensions(zoom) {
    if (!deviceMetadata) return { width: 400, height: 800 };

    const maxHeight = window.innerHeight * 0.65;
    const maxWidth = window.innerWidth * 0.45;

    actualWidth = deviceMetadata.widthPixels;
    actualHeight = deviceMetadata.heightPixels;

    let scale = 1;

    if (zoom === 'fit') {
        const scaleH = maxHeight / actualHeight;
        const scaleW = maxWidth / actualWidth;
        scale = Math.min(scaleH, scaleW, 1);
    } else if (zoom === '50') {
        scale = 0.5;
    } else if (zoom === '100') {
        scale = 1;
    }

    displayScale = scale;

    return {
        width: Math.round(actualWidth * scale),
        height: Math.round(actualHeight * scale)
    };
}

// Draw DP grid
function drawGrid() {
    if (!gridCanvas || !deviceMetadata) return;

    const ctx = gridCanvas.getContext('2d');
    const canvasWidth = gridCanvas.width;
    const canvasHeight = gridCanvas.height;

    ctx.clearRect(0, 0, canvasWidth, canvasHeight);

    if (!gridEnabled) return;

    const density = deviceMetadata.density;
    // Grid spacing in display pixels (accounting for scale)
    const hSpacingPx = horizontalSpacing * density * displayScale;
    const vSpacingPx = verticalSpacing * density * displayScale;

    // Ensure minimum spacing to avoid too many lines
    if (hSpacingPx < 2 || vSpacingPx < 2) return;

    ctx.strokeStyle = gridColor;
    ctx.lineWidth = 1;

    // Calculate offset within one grid cell
    const offsetX = ((gridOffset.x % hSpacingPx) + hSpacingPx) % hSpacingPx;
    const offsetY = ((gridOffset.y % vSpacingPx) + vSpacingPx) % vSpacingPx;

    // Draw vertical lines
    if (verticalLinesEnabled) {
        ctx.beginPath();
        for (let x = offsetX; x <= canvasWidth; x += hSpacingPx) {
            ctx.moveTo(Math.round(x) + 0.5, 0);
            ctx.lineTo(Math.round(x) + 0.5, canvasHeight);
        }
        ctx.stroke();
    }

    // Draw horizontal lines
    if (horizontalLinesEnabled) {
        ctx.beginPath();
        for (let y = offsetY; y <= canvasHeight; y += vSpacingPx) {
            ctx.moveTo(0, Math.round(y) + 0.5);
            ctx.lineTo(canvasWidth, Math.round(y) + 0.5);
        }
        ctx.stroke();
    }
}

// Setup grid controls
function setupGridControls() {
    // Horizontal spacing slider
    document.getElementById('horizontalSpacingSlider').addEventListener('input', (e) => {
        horizontalSpacing = parseInt(e.target.value);
        document.getElementById('horizontalSpacingValue').textContent = horizontalSpacing + 'dp';
        drawGrid();
    });

    // Vertical spacing slider
    document.getElementById('verticalSpacingSlider').addEventListener('input', (e) => {
        verticalSpacing = parseInt(e.target.value);
        document.getElementById('verticalSpacingValue').textContent = verticalSpacing + 'dp';
        drawGrid();
    });

    // Color buttons
    document.querySelectorAll('.grid-color-btn').forEach(btn => {
        btn.addEventListener('click', () => {
            gridColor = btn.getAttribute('data-color');
            document.querySelectorAll('.grid-color-btn').forEach(b => b.classList.remove('selected'));
            btn.classList.add('selected');
            drawGrid();
        });
    });

    // Toggle vertical lines
    document.getElementById('toggleVerticalLinesBtn').addEventListener('click', (e) => {
        verticalLinesEnabled = !verticalLinesEnabled;
        e.target.classList.toggle('active', verticalLinesEnabled);
        drawGrid();
    });

    // Toggle horizontal lines
    document.getElementById('toggleHorizontalLinesBtn').addEventListener('click', (e) => {
        horizontalLinesEnabled = !horizontalLinesEnabled;
        e.target.classList.toggle('active', horizontalLinesEnabled);
        drawGrid();
    });

    // Toggle grid button
    document.getElementById('toggleGridBtn').addEventListener('click', (e) => {
        gridEnabled = !gridEnabled;
        e.target.classList.toggle('active', gridEnabled);
        drawGrid();
    });

    // Grid settings button
    document.getElementById('gridSettingsBtn').addEventListener('click', () => {
        const panel = document.getElementById('gridSettingsPanel');
        panel.classList.toggle('sm-panel-hidden');
    });

    // Zoom controls
    document.querySelectorAll('.sm-zoom-btn').forEach(btn => {
        btn.addEventListener('click', () => {
            document.querySelectorAll('.sm-zoom-btn').forEach(b => b.classList.remove('active'));
            btn.classList.add('active');
            currentZoom = btn.getAttribute('data-zoom');
            updateScreenshotDisplay();
        });
    });
}

// Update screenshot display with current zoom
function updateScreenshotDisplay() {
    if (!screenshotImage || !latestScreenshotUrl) return;

    const dims = getDisplayDimensions(currentZoom);
    const container = document.getElementById('screenshotContainer');

    container.innerHTML = createDeviceFrame(latestScreenshotUrl, dims.width, dims.height);

    // Re-setup canvas and events
    gridCanvas = document.getElementById('gridOverlay');
    setupCanvasEvents();
    drawGrid();

    // Re-setup color picker canvas
    setupColorPickerCanvas();

    // Update device info with new scale
    updateDeviceInfo();
}

// Create device frame HTML
function createDeviceFrame(imageUrl, width, height) {
    const framePadding = Math.max(8, Math.round(10 * displayScale));
    const notchWidth = Math.max(50, Math.round(100 * displayScale));
    const notchHeight = Math.max(12, Math.round(24 * displayScale));
    const borderRadius = Math.max(12, Math.round(24 * displayScale));
    const cursorStyle = colorPickerEnabled ? 'crosshair' : 'move';

    return '<div class="sm-device-frame" style="padding: ' + framePadding + 'px;">' +
        '<div class="sm-device-notch" style="width: ' + notchWidth + 'px; height: ' + notchHeight + 'px;"></div>' +
        '<div class="sm-device-screen" style="border-radius: ' + borderRadius + 'px; width: ' + width + 'px; height: ' + height + 'px;">' +
            '<img id="deviceScreenshot" src="' + imageUrl + '" style="display: block; width: ' + width + 'px; height: ' + height + 'px;" alt="Device Screenshot" />' +
            '<canvas id="gridOverlay" class="sm-grid-overlay" width="' + width + '" height="' + height + '" style="cursor: ' + cursorStyle + ';"></canvas>' +
        '</div>' +
    '</div>';
}

// Setup canvas events for grid dragging and color picking
function setupCanvasEvents() {
    if (!gridCanvas) return;

    gridCanvas.addEventListener('mousedown', (e) => {
        if (colorPickerEnabled) return;
        e.preventDefault();
        isDragging = true;
        dragStart = { x: e.clientX - gridOffset.x, y: e.clientY - gridOffset.y };
        gridCanvas.style.cursor = 'grabbing';
    });

    gridCanvas.addEventListener('mousemove', (e) => {
        if (isDragging && !colorPickerEnabled) {
            gridOffset.x = e.clientX - dragStart.x;
            gridOffset.y = e.clientY - dragStart.y;
            drawGrid();
        }
        // Color picker move handler
        handleColorPickerMove(e);
    });

    gridCanvas.addEventListener('mouseup', () => {
        if (isDragging) {
            isDragging = false;
            gridCanvas.style.cursor = colorPickerEnabled ? 'crosshair' : 'move';
        }
    });

    gridCanvas.addEventListener('mouseleave', () => {
        if (isDragging) {
            isDragging = false;
            gridCanvas.style.cursor = colorPickerEnabled ? 'crosshair' : 'move';
        }
    });

    // Color picker click
    gridCanvas.addEventListener('click', handleColorPickerClick);
}

// Setup color picker
function setupColorPicker() {
    document.getElementById('colorPickerBtn').addEventListener('click', toggleColorPicker);

    // ESC key to exit
    document.addEventListener('keydown', (e) => {
        if (e.key === 'Escape' && colorPickerEnabled) {
            toggleColorPicker();
        }
    });

    // Click to copy color values
    document.getElementById('hexRow').addEventListener('click', () => {
        copyToClipboard(document.getElementById('colorHex').textContent);
        showToast('HEX color copied!', 'success');
    });

    document.getElementById('rgbRow').addEventListener('click', () => {
        const rgb = document.getElementById('colorRgb').textContent;
        copyToClipboard('rgb(' + rgb + ')');
        showToast('RGB color copied!', 'success');
    });

    document.getElementById('androidRow').addEventListener('click', () => {
        copyToClipboard(document.getElementById('colorAndroid').textContent);
        showToast('Android color copied!', 'success');
    });

    // Setup magnifier canvas
    const magnifierEl = document.getElementById('magnifierCanvas');
    magnifierEl.innerHTML = '';
    const canvas = document.createElement('canvas');
    canvas.width = 90;
    canvas.height = 90;
    magnifierEl.appendChild(canvas);
    magnifierCtx = canvas.getContext('2d');
    magnifierCtx.imageSmoothingEnabled = false;
}

// Setup color picker canvas at original resolution
function setupColorPickerCanvas() {
    if (!screenshotImage) return;

    colorPickerCanvas = document.createElement('canvas');
    colorPickerCanvas.width = actualWidth;
    colorPickerCanvas.height = actualHeight;
    const ctx = colorPickerCanvas.getContext('2d');
    ctx.drawImage(screenshotImage, 0, 0, actualWidth, actualHeight);
}

// Toggle color picker mode
function toggleColorPicker() {
    colorPickerEnabled = !colorPickerEnabled;
    const btn = document.getElementById('colorPickerBtn');
    const panel = document.getElementById('colorPickerPanel');

    if (colorPickerEnabled) {
        btn.classList.add('active');
        panel.classList.remove('sm-panel-hidden');
        if (gridCanvas) gridCanvas.style.cursor = 'crosshair';
    } else {
        btn.classList.remove('active');
        panel.classList.add('sm-panel-hidden');
        if (gridCanvas) gridCanvas.style.cursor = 'move';
    }
}

// Handle color picker mouse move
function handleColorPickerMove(e) {
    if (!colorPickerEnabled || !colorPickerCanvas || !gridCanvas) return;

    const rect = gridCanvas.getBoundingClientRect();
    const displayX = e.clientX - rect.left;
    const displayY = e.clientY - rect.top;

    // Bounds check on display coordinates
    if (displayX < 0 || displayX >= rect.width || displayY < 0 || displayY >= rect.height) return;

    // Convert display coordinates to actual image coordinates
    const actualX = Math.floor(displayX / displayScale);
    const actualY = Math.floor(displayY / displayScale);

    // Bounds check on actual coordinates
    if (actualX < 0 || actualX >= actualWidth || actualY < 0 || actualY >= actualHeight) return;

    // Get pixel color
    const color = getPixelColor(actualX, actualY);
    if (color) {
        updateColorDisplay(color, actualX, actualY);
        updateMagnifier(actualX, actualY);
    }
}

// Handle color picker click
function handleColorPickerClick(e) {
    if (!colorPickerEnabled || !colorPickerCanvas || !gridCanvas) return;

    const rect = gridCanvas.getBoundingClientRect();
    const displayX = e.clientX - rect.left;
    const displayY = e.clientY - rect.top;

    if (displayX < 0 || displayX >= rect.width || displayY < 0 || displayY >= rect.height) return;

    const actualX = Math.floor(displayX / displayScale);
    const actualY = Math.floor(displayY / displayScale);

    if (actualX < 0 || actualX >= actualWidth || actualY < 0 || actualY >= actualHeight) return;

    const color = getPixelColor(actualX, actualY);
    if (color) {
        const hexColor = rgbToHex(color.r, color.g, color.b);
        copyToClipboard(hexColor);
        showToast('Color ' + hexColor + ' copied!', 'success');
    }
}

// Get pixel color from original resolution canvas
function getPixelColor(x, y) {
    if (!colorPickerCanvas) return null;

    try {
        const ctx = colorPickerCanvas.getContext('2d');
        const imageData = ctx.getImageData(x, y, 1, 1);
        const data = imageData.data;

        return {
            r: data[0],
            g: data[1],
            b: data[2],
            a: data[3]
        };
    } catch (e) {
        console.error('Error getting pixel color:', e);
        return null;
    }
}

// Update magnifier preview
function updateMagnifier(x, y) {
    if (!magnifierCtx || !colorPickerCanvas) return;

    const size = 9; // 9x9 pixel grid
    const halfSize = Math.floor(size / 2);
    const pixelSize = 10; // Each pixel is 10x10 in magnifier

    magnifierCtx.fillStyle = '#000';
    magnifierCtx.fillRect(0, 0, 90, 90);

    // Draw zoomed pixels
    for (let dy = -halfSize; dy <= halfSize; dy++) {
        for (let dx = -halfSize; dx <= halfSize; dx++) {
            const px = x + dx;
            const py = y + dy;

            let color = { r: 0, g: 0, b: 0, a: 255 };
            if (px >= 0 && px < actualWidth && py >= 0 && py < actualHeight) {
                color = getPixelColor(px, py) || color;
            }

            magnifierCtx.fillStyle = 'rgb(' + color.r + ',' + color.g + ',' + color.b + ')';
            magnifierCtx.fillRect(
                (dx + halfSize) * pixelSize,
                (dy + halfSize) * pixelSize,
                pixelSize,
                pixelSize
            );
        }
    }

    // Draw center crosshair
    magnifierCtx.strokeStyle = 'rgba(255,255,255,0.8)';
    magnifierCtx.lineWidth = 2;
    magnifierCtx.strokeRect(halfSize * pixelSize + 1, halfSize * pixelSize + 1, pixelSize - 2, pixelSize - 2);
}

// Update color display
function updateColorDisplay(color, x, y) {
    const hexColor = rgbToHex(color.r, color.g, color.b);
    const androidColor = rgbToAndroidHex(color.r, color.g, color.b, color.a);

    document.getElementById('colorPreview').style.background = 'rgb(' + color.r + ',' + color.g + ',' + color.b + ')';
    document.getElementById('colorHex').textContent = hexColor;
    document.getElementById('colorRgb').textContent = color.r + ', ' + color.g + ', ' + color.b;
    document.getElementById('colorAndroid').textContent = androidColor;
    document.getElementById('pixelPosition').textContent = 'x: ' + x + ', y: ' + y;
}

// RGB to HEX conversion
function rgbToHex(r, g, b) {
    return '#' + [r, g, b].map(function(x) {
        const hex = x.toString(16);
        return hex.length === 1 ? '0' + hex : hex;
    }).join('').toUpperCase();
}

// RGB to Android HEX format
function rgbToAndroidHex(r, g, b, a) {
    const alpha = Math.round(a).toString(16).padStart(2, '0').toUpperCase();
    const hex = rgbToHex(r, g, b);
    return '#' + alpha + hex.substring(1);
}

// Copy to clipboard
function copyToClipboard(text) {
    if (navigator.clipboard && navigator.clipboard.writeText) {
        navigator.clipboard.writeText(text).catch(function(err) {
            console.error('Failed to copy:', err);
            fallbackCopy(text);
        });
    } else {
        fallbackCopy(text);
    }
}

function fallbackCopy(text) {
    const textArea = document.createElement('textarea');
    textArea.value = text;
    textArea.style.position = 'fixed';
    textArea.style.left = '-999999px';
    document.body.appendChild(textArea);
    textArea.focus();
    textArea.select();
    try {
        document.execCommand('copy');
    } catch (err) {
        console.error('Fallback copy failed:', err);
    }
    document.body.removeChild(textArea);
}

// Update status display
function updateStatus(message, type) {
    type = type || 'info';
    const statusBar = document.getElementById('captureStatus');
    statusBar.style.display = 'flex';

    const dot = statusBar.querySelector('.sm-status-dot');
    const text = statusBar.querySelector('.sm-status-text');

    dot.className = 'sm-status-dot';
    if (type === 'success') dot.classList.add('success');
    else if (type === 'loading') dot.classList.add('loading');
    else if (type === 'error') dot.classList.add('error');

    text.textContent = message;
}

// Update device info display
function updateDeviceInfo() {
    if (!deviceMetadata) return;

    const content = document.getElementById('deviceInfoContent');
    const grid = document.createElement('div');
    grid.className = 'sm-info-grid';
    const addInfo = (label, value) => {
        const item = document.createElement('div');
        item.className = 'sm-info-item';
        const labelElement = document.createElement('label');
        labelElement.textContent = label;
        const valueElement = document.createElement('value');
        valueElement.textContent = value;
        item.append(labelElement, valueElement);
        grid.append(item);
    };
    addInfo('Resolution', deviceMetadata.widthPixels + '×' + deviceMetadata.heightPixels);
    addInfo('Density', deviceMetadata.density + 'x (' + deviceMetadata.densityDpi + 'dpi)');
    addInfo('DP Size', deviceMetadata.widthDp + '×' + deviceMetadata.heightDp + 'dp');
    addInfo('Scale', Math.round(displayScale * 100) + '%');
    content.replaceChildren(grid);
}

// Show toolbar buttons
function showToolbarButtons() {
    document.getElementById('downloadBtn').style.display = 'inline-flex';
    document.getElementById('toggleGridBtn').style.display = 'inline-flex';
    document.getElementById('colorPickerBtn').style.display = 'inline-flex';
    document.getElementById('gridSettingsBtn').style.display = 'inline-flex';
    document.getElementById('zoomControls').style.display = 'flex';
}

// Reset grid offset for new captures
function resetGridOffset() {
    gridOffset = { x: 0, y: 0 };
}

// Main capture button handler
document.getElementById('captureBtn').addEventListener('click', async function() {
    const btn = document.getElementById('captureBtn');
    const container = document.getElementById('screenshotContainer');

    try {
        btn.disabled = true;
        btn.textContent = '⏳ Capturing...';
        updateStatus('Fetching device info...', 'loading');

        // Fetch metadata
        await fetchDeviceMetadata();

        if (!deviceMetadata) {
            throw new Error('Failed to get device metadata');
        }

        updateStatus('Capturing screenshot...', 'loading');

        const response = await fetch('/api/screen/capture');

        if (response.ok && response.headers.get('content-type') && response.headers.get('content-type').includes('image')) {
            const blob = await response.blob();
            const imageUrl = URL.createObjectURL(blob);

            if (latestScreenshotUrl) {
                URL.revokeObjectURL(latestScreenshotUrl);
            }
            latestScreenshotUrl = imageUrl;

            // Reset grid offset for new capture
            resetGridOffset();

            // Load image
            const img = new Image();
            img.onload = function() {
                screenshotImage = img;

                // Hide empty state
                const emptyState = document.getElementById('emptyState');
                if (emptyState) emptyState.style.display = 'none';

                // Get display dimensions
                const dims = getDisplayDimensions(currentZoom);

                // Create device frame
                container.innerHTML = createDeviceFrame(imageUrl, dims.width, dims.height);

                // Setup canvas
                gridCanvas = document.getElementById('gridOverlay');
                setupCanvasEvents();
                drawGrid();

                // Setup color picker canvas
                setupColorPickerCanvas();

                // Update UI
                updateDeviceInfo();
                showToolbarButtons();
                updateStatus('Screenshot captured successfully', 'success');

                // Download button
                document.getElementById('downloadBtn').onclick = function() {
                    const a = document.createElement('a');
                    a.href = imageUrl;
                    a.download = 'screenshot_' + Date.now() + '.png';
                    a.click();
                    showToast('Screenshot downloaded!', 'success');
                };

                showToast('Screenshot captured!', 'success');
            };

            img.src = imageUrl;
        } else {
            const errorText = await response.text();
            var errorData;
            try {
                errorData = JSON.parse(errorText);
            } catch (e) {
                errorData = { error: errorText || 'Unknown error' };
            }
            throw new Error(errorData.error || 'Failed to capture screenshot');
        }
    } catch (error) {
        console.error('Capture error:', error);
        updateStatus('Error: ' + error.message, 'error');
        showToast('Failed: ' + error.message, 'error');

        const errorState = document.createElement('div');
        errorState.className = 'sm-empty-state';
        const icon = document.createElement('div');
        icon.className = 'emoji';
        icon.style.color = '#f44336';
        icon.textContent = '❌';
        const heading = document.createElement('h3');
        heading.style.color = '#f44336';
        heading.textContent = 'Capture Failed';
        const message = document.createElement('p');
        message.textContent = error.message;
        errorState.append(icon, heading, message);
        container.replaceChildren(errorState);
    } finally {
        btn.disabled = false;
        btn.textContent = '📸 Capture Screenshot';
    }
});

// Toast notification
function showToast(message, type) {
    type = type || 'info';
    const existing = document.querySelector('.sm-toast');
    if (existing) existing.remove();

    const toast = document.createElement('div');
    toast.className = 'sm-toast ' + type;
    toast.textContent = message;
    document.body.appendChild(toast);

    setTimeout(function() {
        toast.style.opacity = '0';
        toast.style.transform = 'translateX(100%)';
        toast.style.transition = 'all 0.3s ease';
        setTimeout(function() { toast.remove(); }, 300);
    }, 3000);
}

// Initialize
setupGridControls();
setupColorPicker();
