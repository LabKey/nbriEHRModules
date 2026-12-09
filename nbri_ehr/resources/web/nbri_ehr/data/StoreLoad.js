/*
 * Copyright (c) 2026 LabKey Corporation
 *
 * Licensed under the Apache License, Version 2.0: http://www.apache.org/licenses/LICENSE-2.0
 */
Ext4.ns('NBRI_EHR');

// This file loads stores frequently required for forms. Ensures lookup values are properly loaded in the store manager before the form is rendered.

(function getProtocolStore(){
    if (EHR._protocolStore)
        return EHR._protocolStore;

    var storeId = ['ehr', 'protocol', 'protocol', 'title'].join('||');

    var ctx = EHR.Utils.getEHRContext();

    EHR._protocolStore = Ext4.StoreMgr.get(storeId) || new LABKEY.ext4.data.Store({
        type: 'labkey-store',
        containerPath: ctx ? ctx['EHRStudyContainer'] : null,
        schemaName: 'ehr',
        queryName: 'protocol',
        columns: 'protocol,title',
        sort: 'title,protocol',
        filterArray: [LABKEY.Filter.create('isActive', true, LABKEY.Filter.Types.EQUAL)],
        storeId: storeId,
        autoLoad: true
    });

    return EHR._protocolStore;
})();

(function getSexStore(){
    if (EHR._sexStore)
        return EHR._sexStore;

    var storeId = ['ehr_lookups', 'gender_codes', 'code', 'meaning'].join('||');

    var ctx = EHR.Utils.getEHRContext();

    EHR._sexStore = Ext4.StoreMgr.get(storeId) || new LABKEY.ext4.data.Store({
        type: 'labkey-store',
        containerPath: ctx ? ctx['EHRStudyContainer'] : null,
        schemaName: 'ehr_lookups',
        queryName: 'gender_codes',
        columns: 'code,meaning',
        sort: 'meaning',
        storeId: storeId,
        autoLoad: true
    });

    return EHR._sexStore;
})();

(function getLabPanelsStore(){
    if (NBRI_EHR._labworkServicesStore)
        return NBRI_EHR._labworkServicesStore;

    var ctx = EHR.Utils.getEHRContext();

    var storeId = ['ehr_lookups', 'labwork_services', 'servicename', 'servicename'].join('||');

    NBRI_EHR._labworkServicesStore = Ext4.create('LABKEY.ext4.Store', {
        type: 'labkey-store',
        schemaName: 'ehr_lookups',
        containerPath: ctx ? ctx['EHRStudyContainer'] : null,
        queryName: 'labwork_services',
        sort: 'chargetype,servicename,outsidelab',
        columns: 'chargetype,collectionmethod,container,dataset,datedisabled,method,outsidelab,rowid,servicename,tissue,dataset/category',
        storeId: storeId,
        autoLoad: true
    });

    return NBRI_EHR._labworkServicesStore;
})();