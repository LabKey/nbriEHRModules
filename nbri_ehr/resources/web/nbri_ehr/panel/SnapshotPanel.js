/*
 * Copyright (c) 2026 LabKey Corporation
 *
 * Licensed under the Apache License, Version 2.0: http://www.apache.org/licenses/LICENSE-2.0
 */
Ext4.define('NBRI_EHR.panel.SnapshotPanel', {
    extend: 'EHR.panel.SnapshotPanel',
    alias: 'widget.nbri_ehr-snapshotpanel',

    initComponent: function() {
        Ext4.apply(this, {
            defaults: {
                border: false,
            },
            showExtendedInformation: true,
            items: this.getItems(),
        });

        this.callParent();


        this.on('afterrender', function() {

            var displayField = this.down('displayfield[name=flags]');
            if (displayField && displayField.getEl()) {

                // The flags div is re-rendered on every load, so listen on the field and match the div per click
                displayField.getEl().on('click', function(e) {
                    var flagsEl = e.getTarget('#nbriFlagsLink', null, true);
                    if (!flagsEl || !this.subjectId || e.getTarget('a.nbri-flag-value-link'))
                        return;

                    e.preventDefault();
                    NBRI_EHR.Utils.showFlagPopup(this.subjectId, flagsEl);
                }, this);

                // Native title tooltips wait about a second before showing, and that delay can't be shortened
                var tip = Ext4.create('Ext.tip.ToolTip', {
                    target: displayField.getEl(),
                    delegate: 'a.nbri-flag-value-link',
                    showDelay: 100,
                    dismissDelay: 0,
                    listeners: {
                        beforeshow: function(tip) {
                            var description = tip.triggerElement.getAttribute('data-description');
                            if (!description)
                                return false;
                            tip.update(Ext4.String.htmlEncode(description));
                        }
                    }
                });
                this.on('destroy', tip.destroy, tip);
            }
        });
    },

    onLoad: function(ids, resultMap){
        if (ids && ids.length && ids[0] != this.subjectId){
            return;
        }

        this.callParent(arguments);
    },

    getBaseItems: function(){
        return [{
            xtype: 'container',
            border: false,
            defaults: {
                border: false
            },
            items: [{
                xtype: 'container',
                html: '<b>Summary:</b><hr>'
            },{
                bodyStyle: 'padding-bottom: 20px;',
                layout: 'column',
                defaults: {
                    border: false
                },
                items: [{
                    xtype: 'container',
                    columnWidth: 0.25,
                    defaults: {
                        labelWidth: this.defaultLabelWidth,
                        style: 'margin-right: 20px;'
                    },
                    items: [{
                        xtype: 'displayfield',
                        fieldLabel: 'Location',
                        name: 'location'
                    },{
                        xtype: 'displayfield',
                        hidden: this.redacted,
                        name: 'protocolAssignment',
                        fieldLabel: 'Protocol'
                    },{
                        xtype: 'displayfield',
                        hidden: this.redacted,
                        name: 'projectAssignment',
                        fieldLabel: 'Project'
                    },{
                        xtype: 'displayfield',
                        fieldLabel: 'Source',
                        name: 'source'
                    }]
                },{
                    xtype: 'container',
                    columnWidth: 0.25,
                    defaults: {
                        labelWidth: this.defaultLabelWidth,
                        style: 'margin-right: 20px;'
                    },
                    items: [{
                        xtype: 'displayfield',
                        fieldLabel: 'Status',
                        name: 'calculated_status'
                    },{
                        xtype: 'displayfield',
                        fieldLabel: 'Sex',
                        name: 'gender'
                    },{
                        xtype: 'displayfield',
                        fieldLabel: 'Species',
                        name: 'species'
                    },{
                        xtype: 'displayfield',
                        fieldLabel: 'Age',
                        name: 'age'
                    }]
                },{
                    xtype: 'container',
                    columnWidth: 0.35,
                    defaults: {
                        labelWidth: this.defaultLabelWidth,
                        style: 'margin-right: 20px;'
                    },
                    items: [{
                        xtype: 'displayfield',
                        fieldLabel: 'Flags',
                        name: 'flags'
                    },{
                        xtype: 'displayfield',
                        fieldLabel: 'Last TB',
                        name: 'lastTB'
                    },{
                        xtype: 'displayfield',
                        fieldLabel: 'Pregnant',
                        name: 'pregnant'
                    },{
                        xtype: 'displayfield',
                        fieldLabel: 'BCS',
                        name: 'mostRecentBCS'
                    },{
                        xtype: 'displayfield',
                        fieldLabel: 'Weights',
                        name: 'weights'
                    }]
                }]
            }]
        }];
    },

    appendDemographicsResults: function(toSet, row, id){
        if (!row){
            console.log('Id not found');
            return;
        }

        var animalId = row.getId() || id;
        if (!Ext4.isEmpty(animalId)){
            toSet['animalId'] = LABKEY.Utils.encodeHtml(id);
        }

        var data = row.getData();
        var status = data ? data.necropsy_status : undefined;
        var statusVal = 'Unknown';
        if (status) {
            if (typeof status == 'string') {
                statusVal = status;
            } else {
                statusVal = status[0] && (Object.keys(status[0]).length > 0) ? status[0].necropsy_status : statusVal;
            }
        }
        toSet['calculated_status'] = '<span ' + (statusVal !== 'Alive' ? 'style="background-color:yellow"' : '') + '>'
                + LABKEY.Utils.encodeHtml(statusVal) + '</span>';

        var speciesCode = row.getSpecies();
        toSet['species'] = LABKEY.Utils.encodeHtml((speciesCode ? '[' + speciesCode + '] ' : '') + (row.getSpeciesCommonName() || ''));
        toSet['geographic_origin'] = LABKEY.Utils.encodeHtml(row.getGeographicOrigin());
        toSet['gender'] = LABKEY.Utils.encodeHtml(row.getGender());
        toSet['age'] = LABKEY.Utils.encodeHtml(row.getData()['Id/age/yearsAndMonthsAndDays']);
        toSet['source'] = LABKEY.Utils.encodeHtml(row.getSourceRecord());

        var location;
        if (row.getActiveHousing() && row.getActiveHousing().length){
            var housingRow = row.getActiveHousing();
            location = '';
            if (housingRow)
                location +=  LABKEY.Utils.encodeHtml(housingRow[0]?.['location']);

            if (location){
                location += this.formatStartDate(housingRow[0].date);
            }
        }

        toSet['location'] = location || 'No active housing';
        this.appendProtocolAssignment(toSet, row);
    },

    appendFlags: function(toSet, results){
        // Uncategorized flags use the '' key and display under 'No Category'.
        var categories = [];
        var valuesByCategory = {};
        var ctx = EHR.Utils.getEHRContext() || {};
        if (results){
            Ext4.each(results, function(row){
                if (row['flag/category/omitFromOverview'] === true)
                    return;

                var category = row['flag/category'] ? Ext4.String.trim(row['flag/category']) : '';
                var code = this.getFlagDisplayValue(row);
                if (!code)
                    return;

                var style = row['flag/category/doHighlight'] ? ' style="background-color:yellow"' : '';
                var descriptionAttr = row['flag/description'] ? ' data-description="' + LABKEY.Utils.encodeHtml(row['flag/description']) + '"' : '';

                if (!valuesByCategory[category]) {
                    valuesByCategory[category] = {};
                    categories.push(category);
                }
                var url = LABKEY.ActionURL.buildURL('query', 'executeQuery', ctx['EHRStudyContainer'], {
                    schemaName: 'study',
                    'query.queryName': 'flags',
                    'query.flag~eq': code,
                    'query.isActive~eq': true,
                    'query.qcstate/publicData~eq': true
                });
                valuesByCategory[category][code] = '<a class="nbri-flag-value-link" href="' + url + '" target="_blank"' + style + descriptionAttr + '>' + LABKEY.Utils.encodeHtml(code) + '</a>';
            }, this);
        }

        var rank = function(category){
            if (category === 'Health Status') return 0;
            if (category === 'Secondary') return 2;
            if (!category) return 3;
            return 1;
        };
        categories.sort(function(a, b){
            return (rank(a) - rank(b)) || a.toLowerCase().localeCompare(b.toLowerCase());
        });

        var sections = Ext4.Array.map(categories, function(category){
            return '<div style="padding-left: 10px; text-indent: -10px;"><b>' + LABKEY.Utils.encodeHtml(category || 'No Category') + ':</b> '
                    + Ext4.Array.map(Ext4.Object.getKeys(valuesByCategory[category]).sort(), function(code){
                        return valuesByCategory[category][code];
                    }).join(', ') + '</div>';
        });

        toSet['flags'] = sections.length ? '<div id="nbriFlagsLink">' + sections.join('') + '</div>' : null;
    },

    getFlagDisplayValue: function(row) {
        // Fall back to the raw code when the flag_values lookup doesn't resolve
        return row['flag/value'] || row['flag'];
    },

    appendAssignments: function(toSet, results){
        toSet['projectAssignment'] = null;

        if (this.redacted) {
            return;
        }

        var values = [];
        if (results){
            Ext4.each(results, function(row){
                if (row['project/name']) {
                    values.push(LABKEY.Utils.encodeHtml(row['project/name']) + this.formatStartDate(row['date']));
                }
            }, this);
        }

        toSet['projectAssignment'] = values.length ? values.join('<br>') : 'None';
    },

    appendProtocolAssignment: function(toSet, results){
        let paRecords = results.getData()['protocolAssignments'];
        let values = [];

        if (Ext4.isArray(paRecords) && paRecords.length > 0) {
            Ext4.each(paRecords, function(record) {
                let val = LABKEY.Utils.encodeHtml(record['protocol']);
                if (record['protocol/InvestigatorId/lastName']) {
                    val += ' - ' + LABKEY.Utils.encodeHtml(record['protocol/InvestigatorId/lastName']);
                }
                values.push(val + this.formatStartDate(record['date']));
            }, this);
        }

        toSet['protocolAssignment'] = values.length > 0 ? values.join('<br/>') : 'None';
    },

    formatStartDate: function(value){
        var date = this.showLocationDuration && value ? LDK.ConvertUtils.parseDate(value) : null;
        return date ? ' (' + Ext4.Date.format(date, LABKEY.extDefaultDateFormat) + ')' : '';
    },

    appendRoommateResults: function(toSet, results, id){
        var cagemates = 0;
        var animals = [];
        if (results && results.length){
            var row = results[0];
            if (row.animals){
                animals = row.animals.replace(/( )*,( )*/g, ',');
                animals = animals.split(',');
                animals.sort();
                var index = animals.indexOf(id);
                if (index !== -1) {
                    animals.splice(index, 1);
                }
            }
        }

        toSet['cagemates'] = LABKEY.Utils.encodeHtml(cagemates);  // encoding not currently useful, but future-proofing here

        if (animals.length > 3){
            toSet['cagemates'] = animals.length + ' animals';
        }
        else if (animals.length == 0){
            toSet['cagemates'] = 'None';
        }
        else {
            var html = '';
            var sep = '';
            Ext4.each(animals, function(id) {
                html += sep + '<a href="' + LABKEY.ActionURL.buildURL('ehr', 'participantView', null, {participantId: encodeURIComponent(id)}) + '" target="_blank">' + encodeURIComponent(id) + '</a>';
                sep = ', ';
            });
            toSet['cagemates'] = html;
        }
    },

    appendCaseSummary: function(toSet, results){
        var el = this.down('panel[name=caseSummary]');
        if (!el){
            return;
        }

        results = results || [];
        var filteredResults = [];
        Ext4.Array.forEach(results, function(row){
            var enddate = row.enddate ? LDK.ConvertUtils.parseDate(row.enddate) : null;
            if (!enddate || enddate.getTime() > (new Date()).getTime()){
                filteredResults.push(row);
            }
        }, this);

        el.appendTable({
            rows: filteredResults
        }, [{
            name: 'category',
            label: 'Category'
        },{
            name: 'problemCategory',
            label: 'Problem Area',
            attrs: {
                style: 'width: 150px !important;"'
            }
        },{
            name: 'problemSubcategory',
            label: 'Problem Subcategory',
            attrs: {
                style: 'width: 150px !important;"'
            }
        },{
            name: 'date',
            label: 'Open Date',
            attrs: {
                style: 'width: 120px !important;"'
            },
            dateFormat: LABKEY.extDefaultDateFormat
        },{
            name: 'openRemark',
            label: 'Open Remark',
            maxWidth: 500,
            attrs: {
                style: 'white-space: normal !important;"'
            }
        }]);
    },

    appendParentageResults: function(toSet, results){
        if (results){
            var parentMap = {};
            Ext4.each(results, function(row){
                var parent = row.parent;
                var relationship = row.relationship;

                if (parent && relationship){
                    var text = LABKEY.Utils.encodeHtml(relationship + ' - ' + parent);

                    if (!parentMap[text])
                        parentMap[text] = [];

                    var method = row.method;
                    if (method){
                        parentMap[text].push(LABKEY.Utils.encodeHtml(method));
                    }
                }
            }, this);

            var values = [];
            Ext4.Array.forEach(Ext4.Object.getKeys(parentMap).sort(), function(text){
                parentMap[text] = Ext4.unique(parentMap[text]);
                var subject = text;
                var textParts = text.split(' - ');
                if (textParts.length > 1){
                    subject = textParts[1];
                }

                values.push('<a href="' + LABKEY.ActionURL.buildURL('ehr', 'participantView', null, {participantId: encodeURIComponent(subject)}) + '" target="_blank">' + encodeURIComponent(subject) + '</a>');
            }, this);

            if (values.length)
                toSet['parents'] = values.join('<br>');
        }
        else {
            toSet['parents'] = 'No data';
        }
    },

    appendDataResults: function(toSet, results, id){
        this.callParent(arguments);
        this.appendPregnancy(toSet, results, id);
        this.appendBCS(toSet, results);
    },

    appendBCS: function(toSet, results){
        var data = results ? results.getData() : null;
        var text;
        if (data && data['mostRecentBCS']){
            var date = LDK.ConvertUtils.parseDate(data['mostRecentBCSDate']);
            text = LABKEY.Utils.encodeHtml(data['mostRecentBCS']) + (date ? ' (' + Ext4.Date.format(date, LABKEY.extDefaultDateFormat) + ')' : '');
        }

        toSet['mostRecentBCS'] = text;
    },

    appendPregnancy: function(toSet, results, id){
        // UNKNOWN is a placeholder ID, so the conceptions recorded against it describe no single animal
        if (id && id.toUpperCase() === 'UNKNOWN'){
            toSet['pregnant'] = '';
            return;
        }

        var records = results ? results.getData()['activeConceptions'] : null;
        // getEHRContext returns null when the study container property is unset; fall back to the current container
        var ctx = EHR.Utils.getEHRContext() || {};
        var values = [];

        if (Ext4.isArray(records)){
            Ext4.each(records, function(record){
                var conceptId = record['conceptId'];
                if (conceptId){
                    var url = LABKEY.ActionURL.buildURL('query', 'executeQuery', ctx['EHRStudyContainer'], {
                        schemaName: 'study',
                        'query.queryName': 'conception',
                        'query.conceptId~eq': conceptId
                    });
                    var link = '<a href="' + url + '" target="_blank">' + LABKEY.Utils.encodeHtml(conceptId) + '</a>';

                    // Counted here rather than read off the record because the demographics cache holds a record for up
                    // to 25 hours, which would leave a cached count a day behind the same figure on the dam report
                    var days = this.daysSinceConception(record['date']);
                    if (days !== null){
                        link += ' (' + days + (days === 1 ? ' day' : ' days') + ')';
                    }

                    values.push(link);
                }
            }, this);
        }

        toSet['pregnant'] = values.length ? values.join('<br>') : 'No';
    },

    // Whole days from the conception date to today, both truncated to local midnight so the count ticks over at the
    // same moment the server's does.  Rounded, because a DST boundary leaves the difference an hour short of a multiple.
    daysSinceConception: function(value){
        var date = value ? LDK.ConvertUtils.parseDate(value) : null;
        if (!Ext4.isDate(date)){
            return null;
        }

        var conceptionDay = new Date(date.getFullYear(), date.getMonth(), date.getDate());
        var now = new Date();
        var today = new Date(now.getFullYear(), now.getMonth(), now.getDate());

        return Math.round((today.getTime() - conceptionDay.getTime()) / 86400000);
    }
});