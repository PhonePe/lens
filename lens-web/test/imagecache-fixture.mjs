const root = '/data/user/0/com.example.sandbox/cache';
const modified = Date.UTC(2024, 11, 6, 14, 30, 0);

export const cachedImages = [
    { name: 'hero_banner.png', library: 'Coil', size: 245760, readableSize: '240.0 KB', width: 1200, height: 600, mimeType: 'image/png' },
    { name: 'avatar_42.webp', library: 'Coil', size: 18432, readableSize: '18.0 KB', width: 128, height: 128, mimeType: 'image/webp' },
    { name: 'product_thumb.jpg', library: 'Glide', size: 51200, readableSize: '50.0 KB', width: 0, height: 0, mimeType: 'image/jpeg' }
].map(image => {
    const relativePath = `${image.library.toLowerCase()}_image_cache/${image.name}`;
    return {
        ...image,
        path: `${root}/${relativePath}`,
        relativePath,
        extension: image.name.split('.').pop(),
        lastModified: modified,
        lastModifiedFormatted: '2024-12-06 14:30:00'
    };
});

const libraryStats = library => {
    const images = cachedImages.filter(image => image.library === library);
    return {
        imageCount: images.length,
        totalSize: images.reduce((sum, image) => sum + image.size, 0),
        readableSize: library === 'Coil' ? '258.0 KB' : '50.0 KB',
        directories: [`${root}/${library.toLowerCase()}_image_cache`]
    };
};

export const imageCacheStats = {
    totalImages: cachedImages.length,
    totalSize: cachedImages.reduce((sum, image) => sum + image.size, 0),
    readableTotalSize: '308.0 KB',
    byLibrary: { Coil: libraryStats('Coil'), Glide: libraryStats('Glide') },
    libraries: ['Coil', 'Glide']
};

export function imageCachePage({ library = null, query = null, page = 0, pageSize = 50 } = {}) {
    const matches = cachedImages.filter(image =>
        (!library || image.library.toLowerCase() === library.toLowerCase()) &&
        (!query || image.name.toLowerCase().includes(query.toLowerCase())));
    const totalPages = Math.max(1, Math.ceil(matches.length / pageSize));
    return {
        images: matches.slice(page * pageSize, (page + 1) * pageSize),
        totalImages: matches.length,
        page, pageSize, totalPages,
        hasMore: page + 1 < totalPages,
        library, query
    };
}

export function imageCacheMetadata(path) {
    const image = cachedImages.find(item => item.path === path);
    if (!image) return null;
    const { path: imagePath, name, size, readableSize, lastModified, lastModifiedFormatted, width, height, mimeType, library } = image;
    return { path: imagePath, name, size, readableSize, lastModified, lastModifiedFormatted, width, height, mimeType, library };
}

export const imageCacheEnvelope = data => ({ success: true, data, errorCode: null, message: null });

export const imagePreviewSvg = '<svg xmlns="http://www.w3.org/2000/svg" width="240" height="160" viewBox="0 0 240 160">'
    + '<rect width="240" height="160" fill="#1f3b2c"/><circle cx="70" cy="60" r="24" fill="#4caf50"/>'
    + '<path d="M0 160 L90 80 L150 130 L190 100 L240 150 L240 160 Z" fill="#81c784"/></svg>';
