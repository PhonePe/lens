export const preferences = [
    { fileName: 'preview_settings', key: 'theme', value: 'dark', type: 'String' },
    { fileName: 'preview_settings', key: 'enabled', value: 'true', type: 'Boolean' },
    { fileName: 'preview_settings', key: 'count', value: '5', type: 'Integer' },
    { fileName: 'preview_settings', key: 'tags', value: '[alpha, beta]', type: 'HashSet' },
    { fileName: 'preview_account', key: 'profile', value: '{"name":"Preview"}', type: 'String' }
];

export const preferenceChanges = [{
    fileName: 'preview_settings', key: 'theme', oldValue: 'light', newValue: 'dark',
    changeType: 'edit', timestamp: 1700000000000, valueType: 'String'
}];
