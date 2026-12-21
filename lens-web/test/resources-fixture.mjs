export const resourceStrings = {
    success: true, realLocales: ['es', 'hi'], totalBundledLocales: 12, defaultLocale: 'en-US', count: 3,
    strings: [
        { id: 1, name: 'app_name', resName: 'example.lens:string/app_name', default: 'Lens Example',
            translations: { es: 'Ejemplo de Lens', hi: 'लेंस उदाहरण' }, translatedCount: 2 },
        { id: 2, name: 'welcome_title', resName: 'example.lens:string/welcome_title', default: 'Welcome',
            translations: {}, translatedCount: 0, overridden: true, overrideValue: 'Hello preview' },
        { id: 3, name: 'retry', resName: 'example.lens:string/retry', default: 'Retry', translations: {}, translatedCount: 0 }
    ]
};

export const resourceColors = {
    success: true, count: 2,
    colors: [
        { id: 11, name: 'brand_primary', resName: 'example.lens:color/brand_primary', light: '#FF4CAF50', dark: '#FF2E7D32', hasDarkVariant: true },
        { id: 12, name: 'surface', resName: 'example.lens:color/surface', light: '#FFFFFFFF', dark: '#FFFFFFFF' }
    ]
};

export const resourceDimens = {
    success: true, count: 2, density: 2,
    dimens: [
        { id: 21, name: 'spacing_small', resName: 'example.lens:dimen/spacing_small', px: 16 },
        { id: 22, name: 'card_radius', resName: 'example.lens:dimen/card_radius', px: 24 }
    ]
};

export const resourceExport = {
    success: true, count: 1,
    xml: '<resources>\n    <string name="welcome_title">Hello preview</string>\n</resources>'
};
