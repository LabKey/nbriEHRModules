/*
 * Copyright (c) 2026 LabKey Corporation
 *
 * Licensed under the Apache License, Version 2.0: http://www.apache.org/licenses/LICENSE-2.0
 */

Ext4.define('NBRI_EHR.panel.TabPanelHeader', {
    extend: 'Ext.panel.Panel',
    alias: 'widget.nbri_ehr-tabpanelheader',

    initComponent: function(){
        Ext4.apply(this, {
            defaults: {
                border: false
            }
        });

        this.callParent(arguments);
    }
});