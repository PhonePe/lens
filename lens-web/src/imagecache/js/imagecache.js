let currentPage = 0;
let pageSize = 50;
let currentLibrary = 'all';
let searchQuery = '';
let currentImagePath = '';
let searchTimeout = null;
let libraryStats = {};

async function imageCacheFetch(input, init) {
    const response = await fetch(input, init);
    let envelope;
    try {
        envelope = await response.json();
    } catch {
        envelope = null;
    }
    let body = envelope && typeof envelope.success === 'boolean'
        ? envelope.success
        ? envelope.data ?? {}
        : { error: envelope.message || 'Image cache operation failed', errorCode: envelope.errorCode }
        : { error: `Invalid image cache API response (${response.status})` };
    if (!body || typeof body !== 'object' || Array.isArray(body)) {
        body = { error: `Invalid image cache API response (${response.status})` };
    }
    if (!response.ok && !body?.error) {
        body.error = `Image cache request failed (${response.status})`;
    }
    return new Response(JSON.stringify(body), {
        status: response.status,
        statusText: response.statusText,
        headers: { 'Content-Type': 'application/json' }
    });
}

// Initialize
document.addEventListener('DOMContentLoaded', () => {
    loadStats();
    loadImages();
    setupEventListeners();
});

function setupEventListeners() {
    document.getElementById('searchInput').addEventListener('input', (e) => {
        if (searchTimeout) clearTimeout(searchTimeout);
        searchTimeout = setTimeout(() => {
            searchQuery = e.target.value.trim();
            currentPage = 0;
            loadImages();
        }, 300);
    });

    document.getElementById('pageSizeSelect').addEventListener('change', (e) => {
        pageSize = parseInt(e.target.value);
        currentPage = 0;
        loadImages();
    });

    document.getElementById('refreshBtn').addEventListener('click', () => {
        loadStats();
        loadImages();
    });

    document.getElementById('clearAllBtn').addEventListener('click', () => {
        if (confirm('Are you sure you want to clear ALL cached images? This cannot be undone.')) {
            clearCache('all');
        }
    });

    document.getElementById('deleteImageBtn').addEventListener('click', deleteCurrentImage);

    // Close modal on background click
    document.getElementById('imageModal').addEventListener('click', (e) => {
        if (e.target.id === 'imageModal') closeModal();
    });

    // Close modal on Escape key
    document.addEventListener('keydown', (e) => {
        if (e.key === 'Escape') closeModal();
    });
}

async function loadStats() {
    try {
        const response = await imageCacheFetch('/api/imagecache/stats');
        const data = await response.json();

        if (data.error) {
            showToast(data.error, 'error');
            return;
        }

        document.getElementById('statTotalImages').textContent = data.totalImages || 0;
        document.getElementById('statTotalSize').textContent = data.readableTotalSize || '0 B';

        const libraries = data.libraries || [];
        document.getElementById('statLibraries').textContent = libraries.length;

        // Get Coil stats specifically
        const byLibrary = data.byLibrary || {};
        libraryStats = byLibrary;

        const coilStats = byLibrary['Coil'] || byLibrary['coil'];
        document.getElementById('statCoilImages').textContent = coilStats ? coilStats.imageCount : 0;

        // Generate library tabs
        generateLibraryTabs(libraries, byLibrary);
    } catch (error) {
        console.error('Error loading stats:', error);
        showToast('Failed to load stats', 'error');
    }
}

function generateLibraryTabs(libraries, byLibrary) {
    const container = document.getElementById('libraryTabs');

    // Calculate total count
    let totalCount = 0;
    Object.values(byLibrary).forEach(lib => {
        totalCount += lib.imageCount || 0;
    });

    const makeTab = (library, label, count, active) => {
        const tab = document.createElement('div');
        tab.className = `ic-tab ${active ? 'active' : ''}`;
        tab.addEventListener('click', () => filterByLibrary(library, tab));
        if (library !== 'all') tab.append(document.createTextNode(`${getLibraryIcon(library)} `));
        tab.append(document.createTextNode(label));
        const badge = document.createElement('span');
        badge.className = 'count';
        badge.textContent = count;
        tab.append(' ', badge);
        return tab;
    };
    container.replaceChildren(makeTab('all', 'All', totalCount, currentLibrary === 'all'));

    libraries.forEach(lib => {
        const stats = byLibrary[lib] || {};
        const count = stats.imageCount || 0;
        const isActive = currentLibrary.toLowerCase() === lib.toLowerCase();
        container.appendChild(makeTab(lib, lib, count, isActive));
    });
}

function getLibraryIcon(library) {
    const icons = {
        'coil': '🌀',
        'glide': '🎯',
        'picasso': '🎨',
        'fresco': '🖼️',
        'okhttp': '🌐',
        'other': '📁'
    };
    return icons[library.toLowerCase()] || '📦';
}

function filterByLibrary(library, element) {
    currentLibrary = library;
    currentPage = 0;

    document.querySelectorAll('.ic-tab').forEach(tab => tab.classList.toggle('active', tab === element));

    loadImages();
}

async function loadImages() {
    const grid = document.getElementById('imageGrid');
    grid.innerHTML = `<div class="ic-loading"><div class="ic-spinner"></div><p>Loading images...</p></div>`;

    try {
        let url;
        if (searchQuery) {
            url = `/api/imagecache/search?query=${encodeURIComponent(searchQuery)}&page=${currentPage}&pageSize=${pageSize}`;
        } else if (currentLibrary !== 'all') {
            url = `/api/imagecache/library/${encodeURIComponent(currentLibrary)}?page=${currentPage}&pageSize=${pageSize}`;
        } else {
            url = `/api/imagecache/list?page=${currentPage}&pageSize=${pageSize}`;
        }

        const response = await imageCacheFetch(url);
        const data = await response.json();

        if (data.error) {
            showEmpty('⚠️', 'Error', data.error);
            return;
        }

        const images = data.images || [];

        // Update counts
        document.getElementById('showingCount').textContent = images.length;
        document.getElementById('totalCount').textContent = data.totalImages || 0;

        if (images.length === 0) {
            showEmpty('📭', 'No Images Found', searchQuery ? 'Try a different search term' : 'No cached images in this category');
            document.getElementById('pagination').innerHTML = '';
            return;
        }

        displayImages(images);
        displayPagination(data);

    } catch (error) {
        console.error('Error loading images:', error);
        showEmpty('⚠️', 'Error', 'Failed to load cached images');
    }
}

function displayImages(images) {
    const grid = document.getElementById('imageGrid');
    const fragment = document.createDocumentFragment();
    images.forEach(img => {
        const card = document.createElement('div');
        card.className = 'ic-image-card';
        card.addEventListener('click', () => openImageModal(img.path));
        const preview = document.createElement('div');
        preview.className = 'ic-image-preview';
        const badge = document.createElement('span');
        badge.className = 'library-badge';
        badge.textContent = img.library ?? '';
        const image = document.createElement('img');
        image.src = '/api/imagecache/image?path=' + encodeURIComponent(img.path ?? '');
        image.alt = img.name ?? '';
        const placeholder = document.createElement('span');
        placeholder.className = 'placeholder';
        placeholder.textContent = '🖼️';
        placeholder.style.display = 'none';
        image.addEventListener('error', () => {
            image.style.display = 'none';
            placeholder.style.display = 'block';
        });
        preview.append(badge, image, placeholder);
        const info = document.createElement('div');
        info.className = 'ic-image-info';
        const name = document.createElement('div');
        name.className = 'ic-image-name';
        name.title = img.name ?? '';
        name.textContent = img.name ?? '';
        const meta = document.createElement('div');
        meta.className = 'ic-image-meta';
        const size = document.createElement('span');
        size.className = 'size';
        size.textContent = img.readableSize ?? '';
        meta.appendChild(size);
        if (img.width > 0) {
            const dimensions = document.createElement('span');
            dimensions.className = 'dimensions';
            dimensions.textContent = `${img.width}×${img.height}`;
            meta.appendChild(dimensions);
        }
        info.append(name, meta);
        card.append(preview, info);
        fragment.appendChild(card);
    });
    grid.replaceChildren(fragment);
}

function displayPagination(data) {
    const container = document.getElementById('pagination');
    const totalPages = data.totalPages || 1;

    if (totalPages <= 1) {
        container.innerHTML = '';
        return;
    }

    let html = `
        <button class="ic-page-btn" onclick="goToPage(0)" ${currentPage === 0 ? 'disabled' : ''}>⏮️ First</button>
        <button class="ic-page-btn" onclick="goToPage(${currentPage - 1})" ${currentPage === 0 ? 'disabled' : ''}>◀️ Prev</button>
        <span class="ic-page-info">Page ${currentPage + 1} of ${totalPages}</span>
        <button class="ic-page-btn" onclick="goToPage(${currentPage + 1})" ${!data.hasMore ? 'disabled' : ''}>Next ▶️</button>
        <button class="ic-page-btn" onclick="goToPage(${totalPages - 1})" ${!data.hasMore ? 'disabled' : ''}>Last ⏭️</button>
    `;

    container.innerHTML = html;
}

function goToPage(page) {
    currentPage = page;
    loadImages();
}

async function openImageModal(path) {
    currentImagePath = path;
    const modal = document.getElementById('imageModal');

    // Set image source
    document.getElementById('modalImage').src = '/api/imagecache/image?path=' + encodeURIComponent(path);

    // Load metadata
    try {
        const response = await imageCacheFetch('/api/imagecache/metadata?path=' + encodeURIComponent(path));
        const data = await response.json();

        if (data.error) {
            showToast(data.error, 'error');
            return;
        }

        document.getElementById('modalImageName').textContent = data.name || 'Unknown';
        document.getElementById('detailLibrary').textContent = data.library || 'Unknown';
        document.getElementById('detailDimensions').textContent = data.width > 0 ? `${data.width} × ${data.height} px` : 'Unknown';
        document.getElementById('detailSize').textContent = data.readableSize || 'Unknown';
        document.getElementById('detailFormat').textContent = (data.mimeType || 'Unknown').replace('image/', '').toUpperCase();
        document.getElementById('detailModified').textContent = data.lastModifiedFormatted || 'Unknown';
        document.getElementById('detailPath').textContent = data.path || path;

    } catch (error) {
        console.error('Error loading metadata:', error);
    }

    modal.classList.add('active');
}

function closeModal() {
    document.getElementById('imageModal').classList.remove('active');
    currentImagePath = '';
}

function copyPath() {
    const path = document.getElementById('detailPath').textContent;
    navigator.clipboard.writeText(path)
        .then(() => showToast('Path copied to clipboard!'))
        .catch(() => showToast('Failed to copy path', 'error'));
}

async function deleteCurrentImage() {
    if (!currentImagePath) return;

    if (!confirm('Are you sure you want to delete this image?')) return;

    try {
        const response = await imageCacheFetch('/api/imagecache/delete', {
            method: 'POST',
            headers: { 'Content-Type': 'application/x-www-form-urlencoded' },
            body: 'path=' + encodeURIComponent(currentImagePath)
        });

        const data = await response.json();

        if (data.success) {
            showToast('Image deleted successfully');
            closeModal();
            loadStats();
            loadImages();
        } else {
            showToast(data.error || 'Failed to delete image', 'error');
        }
    } catch (error) {
        console.error('Error deleting image:', error);
        showToast('Failed to delete image', 'error');
    }
}

async function clearCache(library) {
    try {
        const response = await imageCacheFetch('/api/imagecache/clear', {
            method: 'POST',
            headers: { 'Content-Type': 'application/x-www-form-urlencoded' },
            body: 'library=' + encodeURIComponent(library)
        });

        const data = await response.json();

        if (data.success) {
            showToast(`Cleared ${data.deletedCount} images (${data.readableDeletedSize})`);
            loadStats();
            loadImages();
        } else {
            showToast(data.error || 'Failed to clear cache', 'error');
        }
    } catch (error) {
        console.error('Error clearing cache:', error);
        showToast('Failed to clear cache', 'error');
    }
}

function showEmpty(icon, title, message) {
    const empty = document.createElement('div');
    empty.className = 'ic-empty';
    empty.style.gridColumn = '1 / -1';
    const iconElement = document.createElement('div');
    iconElement.className = 'icon';
    iconElement.textContent = icon;
    const heading = document.createElement('h3');
    heading.textContent = title;
    const description = document.createElement('p');
    description.textContent = message;
    empty.append(iconElement, heading, description);
    document.getElementById('imageGrid').replaceChildren(empty);
}

function showToast(message, type = 'success') {
    const existing = document.querySelector('.ic-toast');
    if (existing) existing.remove();

    const toast = document.createElement('div');
    toast.className = 'ic-toast ' + type;
    toast.textContent = message;
    document.body.appendChild(toast);

    setTimeout(() => toast.remove(), 3000);
}

function escapeHtml(text) {
    const div = document.createElement('div');
    div.textContent = text;
    return div.innerHTML;
}
