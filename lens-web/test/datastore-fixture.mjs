export const dataStoreList = {
    files: [
        { name: 'preview_settings', path: '/data/preview/datastore/preview_settings.preferences_pb', size: 96, type: 'Preferences' },
        { name: 'preview_session', path: '/data/preview/datastore/preview_session.preferences_pb', size: 0, type: 'Preferences' }
    ],
    allData: [
        { fileName: 'preview_settings', key: 'theme', value: 'dark', type: 'String' },
        { fileName: 'preview_settings', key: 'launch_count', value: '7', type: 'Integer' },
        { fileName: 'preview_settings', key: 'onboarded', value: 'true', type: 'Boolean' }
    ]
};

export const dataStoreChanges = [{
    fileName: 'preview_settings', key: 'theme', oldValue: 'light', newValue: 'dark',
    changeType: 'edit', timestamp: 1700000000000, valueType: 'String'
}];
