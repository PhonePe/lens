import { test, expect } from '@playwright/test';
import { cachedImages, imageCacheStats, imageCachePage, imageCacheMetadata, imageCacheEnvelope, imagePreviewSvg } from './imagecache-fixture.mjs';

async function requireImageCache(request) {
    const navigation = await (await request.get('/api/lens/features')).json();
    test.skip(!navigation.features.some(feature => feature.id === 'imagecache'), 'Cached Images is disabled in this app');
}

test('Cached Images bundle loads stats, images and navigation', async ({ page, request }) => {
    await requireImageCache(request);
    const errors = [];
    page.on('pageerror', error => errors.push(error.message));
    const stats = (await (await request.get('/api/imagecache/stats')).json()).data;
    const list = (await (await request.get('/api/imagecache/list?page=0&pageSize=50')).json()).data;
    await page.goto('/section/imagecache');
    await expect(page).toHaveURL(/\/web\/imagecache\/index\.html$/);
    await expect(page.locator('.sidebar-tile.active')).toContainText('Cached Images');
    await expect(page.locator('#statTotalImages')).toHaveText(String(stats.totalImages));
    await expect(page.locator('#statLibraries')).toHaveText(String(stats.libraries.length));
    await expect(page.locator('#libraryTabs .ic-tab')).toHaveCount(stats.libraries.length + 1);
    await expect(page.locator('#totalCount')).toHaveText(String(list.totalImages));
    if (list.images.length) await expect(page.locator('.ic-image-card')).toHaveCount(list.images.length);
    else await expect(page.locator('#imageGrid')).toContainText('No Images Found');
    for (const asset of ['css/layout.css', 'css/grid.css', 'css/modals.css', 'js/imagecache.js']) {
        expect((await request.get(`/web/imagecache/${asset}`)).status()).toBe(200);
    }
    expect(errors).toEqual([]);
});

test('Cached Images filters, pages, previews, deletes and clears', async ({ page, context, request }) => {
    await requireImageCache(request);
    let images = structuredClone(cachedImages);
    const writes = [];
    const pageFor = (url, library = null) => {
        const paging = { page: Number(url.searchParams.get('page') || 0), pageSize: Number(url.searchParams.get('pageSize') || 50) };
        const data = imageCachePage({ ...paging, library, query: url.searchParams.get('query') });
        data.images = data.images.filter(image => images.some(item => item.path === image.path));
        data.totalImages = data.images.length;
        return imageCacheEnvelope(data);
    };
    await context.grantPermissions(['clipboard-read', 'clipboard-write']);
    await page.route('**/api/imagecache/stats', route => route.fulfill({ json: imageCacheEnvelope({ ...imageCacheStats, totalImages: images.length }) }));
    await page.route('**/api/imagecache/list?**', route => route.fulfill({ json: pageFor(new URL(route.request().url())) }));
    await page.route('**/api/imagecache/search?**', route => route.fulfill({ json: pageFor(new URL(route.request().url())) }));
    await page.route('**/api/imagecache/library/**', route => {
        const url = new URL(route.request().url());
        return route.fulfill({ json: pageFor(url, decodeURIComponent(url.pathname.split('/').pop())) });
    });
    await page.route('**/api/imagecache/metadata?**', route => route.fulfill({
        json: imageCacheEnvelope(imageCacheMetadata(new URL(route.request().url()).searchParams.get('path')))
    }));
    await page.route('**/api/imagecache/image?**', route => route.fulfill({ body: imagePreviewSvg, contentType: 'image/svg+xml' }));
    await page.route('**/api/imagecache/delete', route => {
        const path = new URLSearchParams(route.request().postData()).get('path');
        writes.push(['delete', path]);
        images = images.filter(image => image.path !== path);
        return route.fulfill({ json: imageCacheEnvelope({ success: true, error: null }) });
    });
    await page.route('**/api/imagecache/clear', route => {
        writes.push(['clear', new URLSearchParams(route.request().postData()).get('library')]);
        const deletedCount = images.length;
        images = [];
        return route.fulfill({ json: imageCacheEnvelope({
            success: true, deletedCount, failedCount: 0, deletedSize: 69632, readableDeletedSize: '68.0 KB', library: 'all', error: null
        }) });
    });
    page.on('dialog', dialog => dialog.accept());

    await page.goto('/section/imagecache');
    const cards = page.locator('.ic-image-card');
    await expect(cards).toHaveCount(3);
    await expect(page.locator('#statTotalSize')).toHaveText('308.0 KB');
    await expect(page.locator('#statCoilImages')).toHaveText('2');
    await expect(page.locator('.ic-tab').first()).toContainText('All 3');
    await expect(cards.first().locator('.dimensions')).toHaveText('1200×600');
    await expect.poll(() => cards.first().locator('img').evaluate(img => img.naturalWidth)).toBeGreaterThan(0);
    await expect(cards.filter({ hasText: 'product_thumb.jpg' }).locator('.dimensions')).toHaveCount(0);

    await page.locator('.ic-tab', { hasText: 'Glide' }).click();
    await expect(page.locator('.ic-tab.active')).toContainText('Glide');
    await expect(cards).toHaveCount(1);
    await page.locator('.ic-tab', { hasText: 'All' }).click();
    await page.locator('#searchInput').fill('avatar');
    await expect(cards).toHaveCount(1);
    await page.locator('#searchInput').fill('missing');
    await expect(page.locator('#imageGrid')).toContainText('Try a different search term');
    await page.locator('#searchInput').fill('');
    await expect(cards).toHaveCount(3);

    await page.locator('#pageSizeSelect').selectOption('25');
    await expect(cards).toHaveCount(3);
    await expect(page.locator('#pagination')).toBeEmpty();

    await cards.filter({ hasText: 'hero_banner.png' }).click();
    await expect(page.locator('#imageModal')).toHaveClass(/active/);
    await expect(page.locator('#modalImageName')).toHaveText('hero_banner.png');
    await expect(page.locator('#detailDimensions')).toHaveText('1200 × 600 px');
    await expect(page.locator('#detailFormat')).toHaveText('PNG');
    await expect(page.locator('#detailPath')).toHaveText(cachedImages[0].path);
    await page.getByRole('button', { name: '📋 Copy Path' }).click();
    await expect(page.locator('.ic-toast')).toHaveText('Path copied to clipboard!');
    expect(await page.evaluate(() => navigator.clipboard.readText())).toBe(cachedImages[0].path);
    await page.keyboard.press('Escape');
    await expect(page.locator('#imageModal')).not.toHaveClass(/active/);

    await cards.filter({ hasText: 'avatar_42.webp' }).click();
    await expect(page.locator('#detailFormat')).toHaveText('WEBP');
    await page.locator('#deleteImageBtn').click();
    await expect(page.locator('.ic-toast')).toHaveText('Image deleted successfully');
    await expect(cards).toHaveCount(2);
    await expect(page.locator('#statTotalImages')).toHaveText('2');

    await page.locator('#clearAllBtn').click();
    await expect(page.locator('.ic-toast')).toHaveText('Cleared 2 images (68.0 KB)');
    await expect(page.locator('#imageGrid')).toContainText('No cached images in this category');
    expect(writes).toEqual([['delete', cachedImages[1].path], ['clear', 'all']]);
});

test('Cached Images pages through results and reports errors', async ({ page, request }) => {
    await requireImageCache(request);
    const requested = [];
    await page.route('**/api/imagecache/stats', route => route.fulfill({ json: imageCacheEnvelope(imageCacheStats) }));
    await page.route('**/api/imagecache/image?**', route => route.fulfill({ body: imagePreviewSvg, contentType: 'image/svg+xml' }));
    await page.route('**/api/imagecache/list?**', route => {
        const url = new URL(route.request().url());
        const current = Number(url.searchParams.get('page'));
        requested.push(current);
        return route.fulfill({ json: imageCacheEnvelope({
            images: [cachedImages[current]], totalImages: 3, page: current, pageSize: 1, totalPages: 3, hasMore: current < 2
        }) });
    });
    await page.route('**/api/imagecache/search?**', route => route.fulfill({
        status: 400, json: { success: false, data: null, errorCode: 'invalid_request', message: 'Page must be non-negative' }
    }));
    await page.goto('/section/imagecache');
    await expect(page.locator('.ic-page-info')).toHaveText('Page 1 of 3');
    await page.getByRole('button', { name: 'Next ▶️' }).click();
    await expect(page.locator('.ic-page-info')).toHaveText('Page 2 of 3');
    await expect(page.locator('.ic-image-card')).toContainText('avatar_42.webp');
    await page.getByRole('button', { name: /Last/ }).click();
    await expect(page.locator('.ic-page-info')).toHaveText('Page 3 of 3');
    await expect(page.getByRole('button', { name: 'Next ▶️' })).toBeDisabled();
    await page.getByRole('button', { name: /First/ }).click();
    await expect(page.locator('.ic-page-info')).toHaveText('Page 1 of 3');
    expect(requested).toEqual([0, 1, 2, 0]);
    await page.locator('#searchInput').fill('bad');
    await expect(page.locator('#imageGrid')).toContainText('Page must be non-negative');
});

test('Cached Images safely renders untrusted image metadata and handles non-JSON responses', async ({ page, request }) => {
    await requireImageCache(request);
    const library = '<img src=x onerror=window.imageCacheInjected=true>';
    const image = {
        ...cachedImages[0],
        name: '<img src=x onerror=window.imageCacheInjected=true>',
        library,
        path: "/unsafe');window.imageCacheInjected=true;//"
    };
    await page.addInitScript(() => { window.imageCacheInjected = false; });
    await page.route('**/api/imagecache/stats', route => route.fulfill({
        json: imageCacheEnvelope({ ...imageCacheStats, libraries: [library], byLibrary: { [library]: { imageCount: 1 } } })
    }));
    await page.route('**/api/imagecache/list?**', route => route.fulfill({
        json: imageCacheEnvelope({ images: [image], totalImages: 1, totalPages: 1, hasMore: false })
    }));
    await page.route('**/api/imagecache/image?**', route => route.fulfill({ body: imagePreviewSvg, contentType: 'image/svg+xml' }));
    await page.route('**/api/imagecache/metadata?**', route => route.fulfill({
        json: imageCacheEnvelope({ ...image, width: 1200, height: 600, mimeType: 'image/png', lastModifiedFormatted: 'Just now' })
    }));
    await page.goto('/section/imagecache');
    await expect(page.locator('.ic-image-name')).toHaveText(image.name);
    await expect(page.locator('.library-badge')).toHaveText(library);
    await expect(page.locator('#libraryTabs img')).toHaveCount(0);
    await page.locator('.ic-image-card').click();
    await expect(page.locator('#imageModal')).toHaveClass(/active/);
    expect(await page.evaluate(() => window.imageCacheInjected)).toBe(false);
    await page.keyboard.press('Escape');

    await page.unroute('**/api/imagecache/list?**');
    await page.route('**/api/imagecache/list?**', route => route.fulfill({ status: 502, body: 'not JSON' }));
    await page.locator('#refreshBtn').click();
    await expect(page.locator('#imageGrid .ic-empty')).toContainText('Invalid image cache API response (502)');
});

test.describe('Android image cache scope', () => {
    test.skip(!process.env.LENS_URL || !process.env.LENS_IMAGE_CACHE_FIXTURE || !process.env.LENS_IMAGE_FILES_FIXTURE,
        'Requires Android and disposable image fixtures');

    test('lists and serves cache images while rejecting files outside cache', async ({ page, request }) => {
        const cacheFile = process.env.LENS_IMAGE_CACHE_FIXTURE;
        const outsideFile = process.env.LENS_IMAGE_FILES_FIXTURE;
        await page.goto('/section/imagecache');
        const list = await request.get('/api/imagecache/search', { params: { query: cacheFile.split('/').pop() } });
        const listBody = await list.json();
        expect(listBody).toMatchObject({ success: true, errorCode: null, message: null });
        expect(listBody.data.images.map(image => image.path)).toContain(cacheFile);
        const stats = await request.get('/api/imagecache/stats');
        expect((await stats.json()).data).toMatchObject({
            totalImages: expect.any(Number),
            byLibrary: expect.any(Object),
            libraries: expect.any(Array)
        });
        const metadata = await request.get('/api/imagecache/metadata', { params: { path: cacheFile } });
        expect((await metadata.json()).data).toMatchObject({
            path: cacheFile,
            name: cacheFile.split('/').pop(),
            size: expect.any(Number),
            width: expect.any(Number),
            height: expect.any(Number)
        });
        expect((await request.get('/api/imagecache/image', { params: { path: cacheFile } })).status()).toBe(200);
        expect((await request.get('/api/imagecache/image', { params: { path: outsideFile } })).status()).toBe(404);
        const denied = await request.post('/api/imagecache/delete', { form: { path: outsideFile } });
        expect(await denied.json()).toMatchObject({
            success: false,
            data: null,
            errorCode: 'not_found',
            message: 'Access denied'
        });
    });

    test('validates pagination for every listing route', async ({ request }) => {
        for (const path of ['/api/imagecache/list', '/api/imagecache/search', '/api/imagecache/library/all']) {
            for (const params of [{ page: '-1' }, { page: 'invalid' }, { pageSize: '0' }, { pageSize: '101' }]) {
                const response = await request.get(path, { params });
                expect(response.status()).toBe(400);
                expect(await response.json()).toMatchObject({
                    success: false,
                    data: null,
                    errorCode: 'invalid_request'
                });
            }
            const largePage = await request.get(path, { params: { page: '2147483647', pageSize: '100' } });
            expect(largePage.status()).toBe(200);
            expect((await largePage.json()).data.images).toEqual([]);
        }
    });

    test('returns consistent JSON errors for missing and out-of-scope paths', async ({ request }) => {
        for (const path of ['/api/imagecache/image', '/api/imagecache/metadata']) {
            const missing = await request.get(path);
            expect(missing.status()).toBe(400);
            expect(missing.headers()['content-type']).toContain('application/json');
            expect(await missing.json()).toMatchObject({
                success: false,
                data: null,
                errorCode: 'invalid_request',
                message: 'Path required'
            });
            const denied = await request.get(path, { params: { path: process.env.LENS_IMAGE_FILES_FIXTURE } });
            expect(denied.status()).toBe(404);
            expect((await denied.json()).success).toBe(false);
        }
        const missing = await request.post('/api/imagecache/delete', { form: {} });
        expect(missing.status()).toBe(400);
        expect(await missing.json()).toMatchObject({
            success: false,
            data: null,
            errorCode: 'invalid_request',
            message: 'Path required'
        });
    });

    test('opens, closes and deletes a disposable cached image', async ({ page, request }) => {
        const cacheFile = process.env.LENS_IMAGE_CACHE_FIXTURE;
        const filename = cacheFile.split('/').pop();
        await page.goto('/section/imagecache');
        const modal = page.locator('#imageModal');
        await expect(modal).toBeHidden();
        await expect(page.locator('.ic-grid-header')).toHaveCSS('display', 'flex');
        await expect(page.locator('.ic-grid-header')).toHaveCSS('border-bottom-width', '1px');
        await page.locator('#searchInput').fill(filename);
        const card = page.locator('.ic-image-card').filter({ hasText: filename });
        await expect(card).toHaveCount(1);
        await expect.poll(() => card.locator('img').evaluate(image => image.naturalWidth)).toBeGreaterThan(0);
        await card.click();
        await expect(modal).toBeVisible();
        await expect(page.locator('#modalImageName')).toHaveText(filename);
        await page.keyboard.press('Escape');
        await expect(modal).toBeHidden();
        await card.click();
        await expect(modal).toBeVisible();
        page.once('dialog', dialog => dialog.accept());
        const deletion = page.waitForResponse(response =>
            response.url().endsWith('/api/imagecache/delete') && response.request().method() === 'POST'
        );
        await page.locator('#deleteImageBtn').click();
        const response = await deletion;
        expect(response.status()).toBe(200);
        expect((await response.json()).success).toBe(true);
        await expect(modal).toBeHidden();
        await expect(card).toHaveCount(0);
        expect((await request.get('/api/imagecache/metadata', { params: { path: cacheFile } })).status()).toBe(404);
    });
});
