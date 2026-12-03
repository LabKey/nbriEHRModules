/*
 * Copyright (c) 2026 LabKey Corporation
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package org.labkey.nbri_ehr.table;

import io.micrometer.common.util.StringUtils;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.labkey.api.data.AbstractTableInfo;
import org.labkey.api.data.ColumnInfo;
import org.labkey.api.data.Container;
import org.labkey.api.data.DataColumn;
import org.labkey.api.data.DisplayColumn;
import org.labkey.api.data.DisplayColumnFactory;
import org.labkey.api.data.HtmlDisplayColumnFactory;
import org.labkey.api.data.JdbcType;
import org.labkey.api.data.MutableColumnInfo;
import org.labkey.api.data.RenderContext;
import org.labkey.api.data.SQLFragment;
import org.labkey.api.data.dialect.SqlDialect;
import org.labkey.api.data.TableInfo;
import org.labkey.api.data.WrappedColumn;
import org.labkey.api.ehr.EHRService;
import org.labkey.api.ehr.security.EHRBehaviorEntryPermission;
import org.labkey.api.ehr.security.EHRClinicalEntryPermission;
import org.labkey.api.ehr.security.EHRDataEntryPermission;
import org.labkey.api.ehr.security.EHRPathologyEntryPermission;
import org.labkey.api.ehr.table.AssignmentAtTimeColumns;
import org.labkey.api.ehr.table.AssignmentAtTimeColumns.AtTimeColumn;
import org.labkey.api.ehr.table.FixedWidthDisplayColumn;
import org.labkey.api.ehr.table.TreatmentLinkConfig;
import org.labkey.api.ehr.table.TreatmentLinkDisplayColumnFactory;
import org.labkey.api.exp.api.StorageProvisioner;
import org.labkey.api.exp.property.Domain;
import org.labkey.api.gwt.client.FacetingBehaviorType;
import org.labkey.api.ldk.table.AbstractTableCustomizer;
import org.labkey.api.query.AliasedColumn;
import org.labkey.api.query.DetailsURL;
import org.labkey.api.query.ExprColumn;
import org.labkey.api.query.FieldKey;
import org.labkey.api.query.FilteredTable;
import org.labkey.api.query.QueryForeignKey;
import org.labkey.api.query.UserSchema;
import org.labkey.api.security.User;
import org.labkey.api.study.Dataset;
import org.labkey.api.study.DatasetTable;
import org.labkey.api.study.StudyService;
import org.labkey.api.util.LinkBuilder;
import org.labkey.api.util.PageFlowUtil;
import org.labkey.api.util.StringExpressionFactory;
import org.labkey.api.view.ActionURL;
import org.labkey.api.view.template.ClientDependency;
import org.labkey.api.writer.HtmlWriter;
import org.labkey.nbri_ehr.NBRI_EHRManager;
import org.labkey.nbri_ehr.NBRI_EHRSchema;
import org.labkey.nbri_ehr.dataentry.form.NBRIClinicalObservationsFormType;
import org.labkey.nbri_ehr.dataentry.form.NBRINecropsyBaseFormType;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public class NBRI_EHRCustomizer extends AbstractTableCustomizer
{
    private static final List<String> NECROPSY_DATASETS = List.of("necropsyRequest", "necropsy", "procedureStaff", "grossPathology",
            "tissueMeasurements", "tissueDisposition", "preliminaryDiagnoses", "histology", "finalDiagnoses", "necropsyFinal");
    private static final FieldKey QC_LABEL_KEY = FieldKey.fromParts("QCState", "Label");

    private static final TreatmentLinkConfig RECORD_TREATMENT = TreatmentLinkConfig.builder()
            .formTypes("Behavior", "Behavioral Rounds", "Bulk Behavior Entry")
            .build();

    public UserSchema getEHRUserSchema(AbstractTableInfo ds, String name)
    {
        Container ehrContainer = EHRService.get().getEHRStudyContainer(ds.getUserSchema().getContainer());
        if (ehrContainer == null)
            return null;

        return getUserSchema(ds, name, ehrContainer);
    }

    // Falls back to the local study when no EHR study container is configured.
    private UserSchema getEHRStudyUserSchema(AbstractTableInfo ds)
    {
        Container ehrContainer = EHRService.get().getEHRStudyContainer(ds.getUserSchema().getContainer());
        return ehrContainer == null ? getUserSchema(ds, "study") : getUserSchema(ds, "study", ehrContainer);
    }

    @Override
    public void customize(TableInfo table)
    {
        if (table instanceof AbstractTableInfo ti)
        {
            doSharedCustomization(ti);
            doTableSpecificCustomizations(ti);
            if (ti instanceof DatasetTable)
            {
                ti.addTriggerFactory(new NBRI_EHRTriggerScriptFactory());
                UserSchema ehrStudy = getEHRStudyUserSchema(ti);
                if (ehrStudy != null)
                    AssignmentAtTimeColumns.addAtTimeCols(ti, ehrStudy, AtTimeColumn.PROJECT, AtTimeColumn.PROTOCOL);
            }

            if (matches(ti, "ehr", "tasks") || matches(table, "ehr", "my_tasks"))
            {
                customizeTasks(ti);
            }

            if (matches(ti, "nbri_ehr", "necropsyTask"))
            {
                customizeNecropsyTask(ti);
            }

            if (NECROPSY_DATASETS.stream().anyMatch(name -> matches(ti, "study", name)))
            {
                addNecropsyReportLink(ti, FieldKey.fromParts("taskid", "formtype"));
                addNecropsyStatus(ti);
            }

            if (matches(ti, "study", "cases"))
            {
                customizeCases(ti);
            }

            if (matches(ti, "study", "demographics"))
            {
                customizeDemographics(ti);
            }

            if (matches(ti, "study", "treatment_order"))
            {
                customizeTreatmentOrder(ti);
            }

            if (matches(ti, "study", "treatmentSchedule"))
            {
                customizeTreatmentSchedule(ti);
            }

            if (matches(ti, "study", "prc_order"))
            {
                customizeProcedureOrder(ti);
            }

            if (matches(table, "study", "clinical_observations") || matches(ti, "study", "observation_order"))
            {
                customizeClinicalObservations((AbstractTableInfo) table);
            }

            if (matches(ti, "study", "observationSchedule"))
            {
                customizeObservationSchedule(ti);
            }

            if (matches(ti, "study", "pairings"))
            {
                customizePairing(ti);
            }

            if (matches(ti, "study", "dailyHealthLog"))
            {
                addDailyHealthEntryList(ti, "entryCodes", "Codes", "code", ", ");
                // remarks can hold commas
                addDailyHealthEntryList(ti, "entryRemarks", "Remarks", "remark", "; ");
            }

            if (matches(ti, "study", "serology"))
            {
                customizeSerology(ti);
            }
        }
    }

    /** One column's non-blank values across the row's log entry in sort order; LabKey SQL's GROUP_CONCAT always sorts its values alphabetically. */
    private void addDailyHealthEntryList(AbstractTableInfo ti, String name, String label, String valueColumn, String separator)
    {
        TableInfo realTable = getRealTable(ti);
        if (ti.getColumn(name) != null || realTable == null)
            return;

        // a folder import customizes the dataset before its columns are defined
        ColumnInfo logEntryId = ti.getColumn("logEntryId");
        ColumnInfo realValue = realTable.getColumn(valueColumn);
        ColumnInfo realSortOrder = realTable.getColumn("sortOrder");
        ColumnInfo realLogEntryId = realTable.getColumn("logEntryId");
        if (logEntryId == null || realValue == null || realSortOrder == null || realLogEntryId == null)
            return;

        SQLFragment sql = new SQLFragment("(SELECT string_agg(NULLIF(TRIM(c.")
                .appendIdentifier(realValue.getSelectIdentifier())
                .append("), ''), ").appendValue(separator).append(" ORDER BY c.")
                .appendIdentifier(realSortOrder.getSelectIdentifier())
                .append(") FROM ").append(realTable.getFromSQL("c"))
                .append(" WHERE c.").appendIdentifier(realLogEntryId.getSelectIdentifier())
                .append(" = ").append(logEntryId.getValueSql(ExprColumn.STR_TABLE_ALIAS)).append(")");

        ExprColumn col = new ExprColumn(ti, name, sql, JdbcType.VARCHAR, logEntryId);
        col.setLabel(label);
        col.setUserEditable(false);
        ti.addColumn(col);
    }

    // The serology results upload supplies objectid
    private void customizeSerology(AbstractTableInfo ti)
    {
        MutableColumnInfo objectId = ti.getMutableColumn("objectid");
        if (objectId != null)
            objectId.setUserEditable(true);
    }

    private void customizePairing(AbstractTableInfo ti)
    {
        if (ti.getUserSchema().getContainer().hasPermission(ti.getUserSchema().getUser(), EHRBehaviorEntryPermission.class))
        {
            appendPairingUpdateCol(ti);
        }
    }

    private void customizeClinicalObservations(AbstractTableInfo ti)
    {
        var categoryCol = ti.getMutableColumn("category");
        if (categoryCol != null)
        {
            UserSchema us = getUserSchema(ti, "ehr");
            if (us != null)
            {
                categoryCol.setFk(QueryForeignKey
                        .from(ti.getUserSchema(), ti.getContainerFilter())
                        .schema(us)
                        .to("observation_types", "value", "value")
                        .raw(true));
            }
        }
    }

    private void customizeDemographics(AbstractTableInfo ti)
    {
        String hxName = "mostRecentHx";
        if (null == ti.getColumn(hxName) && null != ti.getColumn("Id"))
        {
            ColumnInfo idCol = ti.getColumn("Id");
            assert idCol != null;

            int datasetId = StudyService.get().getDatasetIdByName(ti.getUserSchema().getContainer(), "clinRemarks");
            Dataset dataset = StudyService.get().getDataset(ti.getUserSchema().getContainer(), datasetId);

            if (dataset != null && dataset.getDomain() != null)
            {
                String realTableName = dataset.getDomain().getStorageTableName();
                SQLFragment sql = new SQLFragment("(SELECT " + ti.getSqlDialect().getGroupConcat(new SQLFragment("r.hx"), true, false, new SQLFragment(getChr(ti) + "(10)")).getSqlCharSequence() + " FROM studydataset." + realTableName +
                        " r WHERE r.participantId = " + ExprColumn.STR_TABLE_ALIAS + ".participantId AND r.hx IS NOT NULL AND r.date = (SELECT max(date) as expr FROM studydataset." + realTableName + " r2 "
                        + " WHERE r2.participantId = r.participantId AND r2.hx is not null))"
                );
                ExprColumn latestHx = new ExprColumn(ti, hxName, sql, JdbcType.VARCHAR, idCol);
                latestHx.setLabel("Most Recent Hx");
                latestHx.setDisplayColumnFactory(new DisplayColumnFactory()
                {
                    @Override
                    public DisplayColumn createRenderer(ColumnInfo colInfo)
                    {
                        return new FixedWidthDisplayColumn(colInfo, 100);
                    }
                });

                latestHx.setWidth("200");
                ti.addColumn(latestHx);
            }
        }

        if (ti.getColumn("mostRecentClinicalObservations") == null)
        {
            UserSchema us = getUserSchema(ti, "study");
            var col = getWrappedCol(us, ti, "mostRecentClinicalObservations", "mostRecentObservationsClinical", "Id", "Id");
            col.setLabel("Most Recent Clinical Observations");
            col.setDescription("Displays the most recent set of clinical observations for this animal");
            col.setDisplayWidth("150");
            ti.addColumn(col);
        }
    }

    private void customizeCases(AbstractTableInfo ti)
    {
        appendCaseHistoryCol(ti);

        if (ti.getUserSchema().getContainer().hasPermission(ti.getUserSchema().getUser(), EHRClinicalEntryPermission.class))
        {
            appendCaseCheckCol(ti, "caseCheck", "Case Update", "Case Update");
        }

        if (null == ti.getColumn("objectid") || null == ti.getColumn("lsid") || null == ti.getColumn("enddate"))
            return;

        EHRService.get().addIsActiveCol(ti, false, EHRService.EndingOption.activeAfterMidnightTonight, EHRService.EndingOption.activeAfterMidnightTonight);

        String isOpen = "isOpen";
        if (ti.getColumn(isOpen) == null)
        {
            SQLFragment sql2 = new SQLFragment("(CASE " +
                    " WHEN (" + ExprColumn.STR_TABLE_ALIAS + ".lsid) IS NULL THEN " + ti.getSqlDialect().getBooleanFALSE() +
                    " WHEN (" + ExprColumn.STR_TABLE_ALIAS + ".enddate IS NOT NULL AND " + ExprColumn.STR_TABLE_ALIAS + ".enddate <= {fn curdate()}) THEN " + ti.getSqlDialect().getBooleanFALSE() +
                    " ELSE " + ti.getSqlDialect().getBooleanTRUE() + " END)");
            ExprColumn newCol2 = new ExprColumn(ti, isOpen, sql2, JdbcType.BOOLEAN, ti.getColumn("lsid"), ti.getColumn("enddate"));
            newCol2.setLabel("Is Open?");
            newCol2.setDescription("Displays whether this case is still open, which will includes cases that have been closed for review");
            ti.addColumn(newCol2);
        }
    }

    private void appendCaseHistoryCol(AbstractTableInfo ti)
    {
        if (ti.getColumn("caseHistory") != null)
            return;

        var ci = new WrappedColumn(ti.getColumn("Id"), "caseHistory");
        ci.setDisplayColumnFactory(new DisplayColumnFactory()
        {
            @Override
            public DisplayColumn createRenderer(final ColumnInfo colInfo)
            {
                return new DataColumn(colInfo){

                    @Override
                    public @NotNull Set<ClientDependency> getClientDependencies()
                    {
                        Set<ClientDependency> dependencies = super.getClientDependencies();
                        dependencies.add(ClientDependency.fromPath("nbri_ehr/window/NBRIClinicalHistoryWindow.js"));
                        dependencies.add(ClientDependency.fromPath("nbri_ehr/window/NBRICaseHistoryWindow.js"));
                        return dependencies;
                    }

                    @Override
                    public void renderGridCellContents(RenderContext ctx, HtmlWriter out)
                    {
                        String objectid = (String)ctx.get("objectid");
                        String id = (String)getBoundColumn().getValue(ctx);

                        out.write(LinkBuilder.labkeyLink("Show Case Hx").onClick("NBRI_EHR.window.CaseHistoryWindow.showCaseHistory(" + PageFlowUtil.jsString(objectid) + ", " + PageFlowUtil.jsString(id) + ", this)"));
                    }

                    @Override
                    public void addQueryFieldKeys(Set<FieldKey> keys)
                    {
                        super.addQueryFieldKeys(keys);
                        keys.add(FieldKey.fromString("objectid"));
                        keys.add(getBoundColumn().getFieldKey());
                    }

                    @Override
                    public boolean isSortable()
                    {
                        return false;
                    }

                    @Override
                    public boolean isFilterable()
                    {
                        return false;
                    }

                    @Override
                    public boolean isEditable()
                    {
                        return false;
                    }
                };
            }
        });
        ci.setIsUnselectable(false);
        ci.setLabel("Case History");

        ti.addColumn(ci);
    }

    private void appendPairingUpdateCol(AbstractTableInfo ti)
    {
        String name = "updatePairing";
        String label = "Update Pairing";
        if (ti.getColumn(name) != null)
            return;

        var ci = new WrappedColumn(ti.getColumn("Id"), name);
        ci.setDisplayColumnFactory(new DisplayColumnFactory()
        {
            @Override
            public DisplayColumn createRenderer(final ColumnInfo colInfo)
            {
                return new DataColumn(colInfo){

                    @Override
                    public void renderGridCellContents(RenderContext ctx, HtmlWriter out)
                    {
                        ActionURL url = new ActionURL("ehr", "dataEntryForm", ti.getUserSchema().getContainer());
                        if (!ti.getUserSchema().getContainer().hasPermission(ti.getUserSchema().getUser(), EHRBehaviorEntryPermission.class))
                            return;

                        url.addParameter("formType", "Pairing Observations");

                        String taskId = (String)ctx.get("taskid");
                        if (StringUtils.isNotEmpty(taskId))
                        {
                            url.addParameter("taskid", taskId);
                            out.write(LinkBuilder.labkeyLink(label, url).target("_blank"));
                        }
                    }

                    @Override
                    public void addQueryFieldKeys(Set<FieldKey> keys)
                    {
                        super.addQueryFieldKeys(keys);
                        keys.add(FieldKey.fromString("taskid"));
                    }

                    @Override
                    public boolean isSortable()
                    {
                        return false;
                    }

                    @Override
                    public boolean isFilterable()
                    {
                        return false;
                    }

                    @Override
                    public boolean isEditable()
                    {
                        return false;
                    }
                };
            }
        });
        ci.setIsUnselectable(false);
        ci.setLabel(label);
        ci.setWidth("50px");

        ti.addColumn(ci);
    }

    private static final FieldKey TASK_ID = FieldKey.fromString("taskid");
    private static final FieldKey TASK_FORM_TYPE = FieldKey.fromParts("taskid", "formtype");
    private static final FieldKey CASE_QC_LABEL = FieldKey.fromParts("QCState", "Label");

    private void appendCaseCheckCol(AbstractTableInfo ti, String name, String linkLabel, String colLabel)
    {
        if (ti.getColumn(name) != null)
            return;

        var ci = new WrappedColumn(ti.getColumn("Id"), name);
        ci.setDisplayColumnFactory(new DisplayColumnFactory()
        {
            @Override
            public DisplayColumn createRenderer(final ColumnInfo colInfo)
            {
                return new DataColumn(colInfo){

                    @Override
                    public void renderGridCellContents(RenderContext ctx, HtmlWriter out)
                    {
                        String category = (String)ctx.get("category");
                        ActionURL url = new ActionURL("ehr", "dataEntryForm", ti.getUserSchema().getContainer());
                        if ("Behavior".equals(category))
                        {
                            if (!ti.getUserSchema().getContainer().hasPermission(ti.getUserSchema().getUser(), EHRBehaviorEntryPermission.class))
                                return;

                            url.addParameter("formType", "Behavioral Cases");
                        }
                        else
                        {
                            if (!ti.getUserSchema().getContainer().hasPermission(ti.getUserSchema().getUser(), EHRClinicalEntryPermission.class))
                                return;

                            url.addParameter("formType", "Clinical Cases");
                        }

                        // Only a Completed case may start a new task; until then, edits from another task can't change its status
                        String taskId = ctx.get(TASK_ID, String.class);
                        String taskFormType = ctx.get(TASK_FORM_TYPE, String.class);
                        if (taskId != null && taskFormType != null && !"Completed".equals(ctx.get(CASE_QC_LABEL, String.class)))
                        {
                            url.replaceParameter("formType", taskFormType);
                            url.addParameter("taskId", taskId);
                        }
                        else
                        {
                            url.addParameter("caseid", (String)ctx.get("objectid"));
                            url.addParameter("edit", true);
                        }
                        out.write(LinkBuilder.labkeyLink(linkLabel, url).target("_blank"));
                    }

                    @Override
                    public void addQueryFieldKeys(Set<FieldKey> keys)
                    {
                        super.addQueryFieldKeys(keys);
                        keys.add(FieldKey.fromString("objectid"));
                        keys.add(FieldKey.fromString("category"));
                        keys.add(TASK_ID);
                        keys.add(TASK_FORM_TYPE);
                        keys.add(CASE_QC_LABEL);
                    }

                    @Override
                    public boolean isSortable()
                    {
                        return false;
                    }

                    @Override
                    public boolean isFilterable()
                    {
                        return false;
                    }

                    @Override
                    public boolean isEditable()
                    {
                        return false;
                    }
                };
            }
        });
        ci.setIsUnselectable(false);
        ci.setLabel(colLabel);
        ci.setWidth("50px");

        ti.addColumn(ci);
    }

    /** The task's live status; storing it per record would make each later stage re-save the earlier stages' records. */
    private void addNecropsyStatus(AbstractTableInfo ti)
    {
        String name = "necropsyStatus";
        ColumnInfo taskid = ti.getColumn("taskid");
        if (ti.getColumn(name) != null || taskid == null)
            return;

        TableInfo necropsyTask = NBRI_EHRSchema.getInstance().getSchema().getTable("necropsyTask");
        SQLFragment sql = new SQLFragment("(SELECT t.status FROM " + necropsyTask.getSelectName() + " t WHERE t.taskid = " + ExprColumn.STR_TABLE_ALIAS + ".taskid)");
        ExprColumn col = new ExprColumn(ti, name, sql, JdbcType.VARCHAR, taskid);
        col.setLabel("Necropsy Status");
        col.setUserEditable(false);
        col.setReadOnly(true);
        ti.addColumn(col);
    }

    private void customizeNecropsyTask(AbstractTableInfo ti)
    {
        if (ti.getColumn("animalId") == null && ti.getColumn("taskid") != null)
        {
            UserSchema us = getUserSchema(ti, "study");
            if (us != null)
            {
                WrappedColumn animal = new WrappedColumn(ti.getColumn("taskid"), "animalId");
                animal.setLabel("Id");
                animal.setReadOnly(true);
                animal.setUserEditable(false);
                animal.setFk(new QueryForeignKey(QueryForeignKey.from(us, ti.getContainerFilter())
                        .table("necropsyRequest")
                        .key("taskid")
                        .display("Id")));
                ti.addColumn(animal);
            }
        }

        addNecropsyReportLink(ti, FieldKey.fromParts("taskid", "formtype"));
        addNecropsyStageLink(ti, "enterPreliminaryNecropsy", "Preliminary Necropsy", NBRINecropsyBaseFormType.PRELIMINARY);
        addNecropsyStageLink(ti, "enterFinalNecropsy", "Final Necropsy", NBRINecropsyBaseFormType.FINAL);
    }

    /** Opens the given stage's form once the stage before it is complete; pathology staff only. */
    private void addNecropsyStageLink(AbstractTableInfo ti, String name, String label, String formType)
    {
        if (ti.getColumn(name) != null || ti.getColumn("taskid") == null)
            return;

        // the status that must be completed before this stage opens, and the statuses this stage has already reached
        String requiredStatus = NBRINecropsyBaseFormType.FINAL.equals(formType) ? NBRI_EHRManager.NECROPSY_PRELIMINARY_SUBMITTED : NBRI_EHRManager.NECROPSY_REQUEST_PENDING;
        List<String> enteredStatuses = NBRINecropsyBaseFormType.FINAL.equals(formType)
                ? List.of(NBRI_EHRManager.NECROPSY_FINAL_SUBMITTED, NBRI_EHRManager.NECROPSY_FINAL_SUBMITTED_PENDING)
                : List.of(NBRI_EHRManager.NECROPSY_PRELIMINARY_SUBMITTED, NBRI_EHRManager.NECROPSY_FINAL_SUBMITTED, NBRI_EHRManager.NECROPSY_FINAL_SUBMITTED_PENDING);

        WrappedColumn col = new WrappedColumn(ti.getColumn("taskid"), name);
        col.setLabel(label);
        col.setDisplayColumnFactory(colInfo -> new NecropsyLinkColumn(colInfo, FieldKey.fromParts("status"))
        {
            @Override
            public void renderGridCellContents(RenderContext ctx, HtmlWriter out)
            {
                Container c = ti.getUserSchema().getContainer();
                User u = ti.getUserSchema().getUser();
                if (!c.hasPermission(u, EHRPathologyEntryPermission.class))
                    return;

                String taskid = (String) getBoundColumn().getValue(ctx);
                String status = ctx.get(_stageKey, String.class);
                boolean entered = enteredStatuses.contains(status);
                boolean ready = requiredStatus.equals(status) && "Completed".equals(ctx.get(QC_LABEL_KEY, String.class));
                if (taskid == null || !(entered || ready))
                    return;

                ActionURL url = new ActionURL("ehr", "dataEntryForm", c);
                url.addParameter("formType", formType);
                url.addParameter("taskid", taskid);
                url.addParameter("returnUrl", new ActionURL("query", "executeQuery", c)
                        .addParameter("schemaName", "nbri_ehr").addParameter("query.queryName", "necropsyTask").toString());

                out.write(LinkBuilder.labkeyLink((entered ? "Update " : "Enter ") + label, url).target("_blank"));
            }

            @Override
            public void addQueryFieldKeys(Set<FieldKey> keys)
            {
                super.addQueryFieldKeys(keys);
                keys.add(QC_LABEL_KEY);
            }
        });
        ti.addColumn(col);
    }

    private void addNecropsyReportLink(AbstractTableInfo ti, FieldKey stageKey)
    {
        if (ti.getColumn("viewNecropsy") == null && ti.getColumn("taskid") != null)
        {
            WrappedColumn viewNecropsy = new WrappedColumn(ti.getColumn("taskid"), "viewNecropsy");
            viewNecropsy.setLabel("Report");
            viewNecropsy.setDisplayColumnFactory(colInfo -> new NecropsyLinkColumn(colInfo, stageKey)
            {
                @Override
                public void renderGridCellContents(RenderContext ctx, HtmlWriter out)
                {
                    String taskid = (String) getBoundColumn().getValue(ctx);
                    String stage = ctx.get(_stageKey, String.class);
                    if (taskid == null || !NBRINecropsyBaseFormType.STAGES.contains(stage))
                        return;

                    ActionURL url = new ActionURL("ehr", "dataEntryFormDetails", ti.getUserSchema().getContainer());
                    url.addParameter("formType", stage);
                    url.addParameter("taskid", taskid);

                    out.write(LinkBuilder.labkeyLink("View Report", url).target("_blank"));
                }
            });
            ti.addColumn(viewNecropsy);
        }
    }

    /** A non-sortable link column on taskid that also needs the necropsy stage (the task's form type). */
    private abstract static class NecropsyLinkColumn extends DataColumn
    {
        protected final FieldKey _stageKey;

        NecropsyLinkColumn(ColumnInfo colInfo, FieldKey stageKey)
        {
            super(colInfo);
            _stageKey = stageKey;
        }

        @Override
        public void addQueryFieldKeys(Set<FieldKey> keys)
        {
            super.addQueryFieldKeys(keys);
            keys.add(getBoundColumn().getFieldKey());
            keys.add(_stageKey);
        }

        @Override
        public boolean isSortable()
        {
            return false;
        }

        @Override
        public boolean isFilterable()
        {
            return false;
        }

        @Override
        public boolean isEditable()
        {
            return false;
        }
    }

    private void customizeTasks(AbstractTableInfo ti)
    {
        DetailsURL detailsURL = DetailsURL.fromString("/ehr/dataEntryFormDetails.view?formType=${formtype}&taskid=${taskid}");
        ti.setDetailsURL(detailsURL);

        var titleCol = ti.getMutableColumn("title");
        if (titleCol != null)
        {
            titleCol.setURL(detailsURL);
        }

        var rowIdCol = ti.getMutableColumn("rowid");
        if (rowIdCol != null)
        {
            rowIdCol.setURL(detailsURL);
        }

        var updateCol = ti.getMutableColumn("updateTitle");
        if (updateCol == null)
        {
            updateCol = new WrappedColumn(ti.getColumn("title"), "updateTitle");
            ti.addColumn(updateCol);
        }

        var updateTaskId = ti.getMutableColumn("updateTaskId");
        if (updateTaskId == null)
        {
            updateTaskId = new WrappedColumn(ti.getColumn("rowid"), "updateTaskId");
            ti.addColumn(updateTaskId);
        }

        if (ti.getUserSchema().getContainer().hasPermission(ti.getUserSchema().getUser(), EHRDataEntryPermission.class))
        {
            updateCol.setURL(DetailsURL.fromString("/ehr/dataEntryForm.view?formType=${formtype}&taskid=${taskid}"));
            updateTaskId.setURL(DetailsURL.fromString("/ehr/dataEntryForm.view?formType=${formtype}&taskid=${taskid}"));
        }
        else
        {
            updateCol.setURL(detailsURL);
            updateTaskId.setURL(detailsURL);
        }

        updateCol.setLabel("Title");
        updateCol.setHidden(true);

        updateTaskId.setLabel("Task Id");
        updateTaskId.setHidden(true);
    }

    public void doTableSpecificCustomizations(AbstractTableInfo ti)
    {
        if (matches(ti, "study", "housing"))
        {
            customizeHousingTable(ti);
        }
        if (matches(ti, "study", "Animal"))
        {
            customizeAnimalTable(ti);
        }
        if (matches(ti, "ehr", "protocol"))
        {
            customizeProtocolTable(ti);
        }
        if (matches(ti, "ehr", "project"))
        {
            addIsActiveFromEnddate(ti);
        }
        if (matches(ti, "ehr", "protocolExemptions"))
        {
            customizeProtocolExemptions(ti);
        }
        if (matches(ti, "study", "conception"))
        {
            addIsActiveForConception(ti);
            addConceptionDaysCol(ti);
        }
        if (matches(ti, "study", "protocolAssignment"))
        {
            addIsActiveFromEnddate(ti);
        }
        if (matches(ti, "study", "treatment_order"))
        {
            EHRService.get().addIsActiveCol(ti, false, EHRService.EndingOption.activeAfterMidnightTonight, EHRService.EndingOption.activeAfterMidnightTonight);
        }
        if (matches(ti, "study", "observation_order"))
        {
            EHRService.get().addIsActiveCol(ti, false, EHRService.EndingOption.activeAfterMidnightTonight, EHRService.EndingOption.activeAfterMidnightTonight);
        }
        if (matches(ti, "study", "prc_order"))
        {
            EHRService.get().addIsActiveCol(ti, false, EHRService.EndingOption.activeAfterMidnightTonight, EHRService.EndingOption.activeAfterMidnightTonight);
        }
    }

    // Unlike EHRService.addIsActiveCol, a record starting in the future still counts as active.
    private void addIsActiveFromEnddate(AbstractTableInfo ti)
    {
        // a dataset's columns can still be missing while a study import is defining it
        if (ti.getColumn("enddate") == null)
            return;

        String name = "isActive";
        if (ti.getColumn(name) == null)
        {
            SQLFragment sql = new SQLFragment("(CASE " +
                    // when enddate is null, it is active
                    " WHEN (" + ExprColumn.STR_TABLE_ALIAS + ".enddate IS NULL) THEN " + ti.getSqlDialect().getBooleanTRUE());
            sql.append(
                    " WHEN (CAST(" + ExprColumn.STR_TABLE_ALIAS + ".enddate AS DATE) > {fn curdate()}) THEN " + ti.getSqlDialect().getBooleanTRUE() +
                            " ELSE " + ti.getSqlDialect().getBooleanFALSE() +
                            " END)");

            ExprColumn col = new ExprColumn(ti, name, sql, JdbcType.BOOLEAN, ti.getColumn("enddate"));
            col.setLabel("Is Active?");
            ti.addColumn(col);
        }
    }

    private void addIsActiveForConception(AbstractTableInfo ti)
    {
        String name = "isActive";
        if (ti.getColumn(name) != null)
            return;

        String isOpen = openConceptionSql(ti);
        if (isOpen == null)
            return;

        SqlDialect dialect = ti.getSqlDialect();
        SQLFragment sql = new SQLFragment("(CASE WHEN (" + isOpen + ") THEN " + dialect.getBooleanTRUE() + " ELSE " + dialect.getBooleanFALSE() + " END)");

        ExprColumn col = new ExprColumn(ti, name, sql, JdbcType.BOOLEAN, ti.getColumn("conceptid"), ti.getColumn("qcstate"));
        col.setLabel("Is Active?");
        col.setDescription("No birth or pregnancy outcome record has claimed this conception Id.");
        ti.addColumn(col);

        // Customizers run after the query XML column reorder, so listing isActive there does nothing and it lands last
        List<FieldKey> visible = new ArrayList<>(ti.getDefaultVisibleColumns());
        visible.remove(col.getFieldKey());
        int sireIndex = visible.indexOf(FieldKey.fromParts("Sire"));
        visible.add(sireIndex < 0 ? visible.size() : sireIndex + 1, col.getFieldKey());
        ti.setDefaultVisibleColumns(visible);
    }

    // The condition behind isActive, shared with conceptionDays: this conception is public and no public birth or
    // pregnancy outcome record claims its Id.  Null when a piece it needs is missing, which drops both calculated
    // columns rather than leaving one of them lying about the other.
    private @Nullable String openConceptionSql(AbstractTableInfo ti)
    {
        // both columns back the expression below, so neither may be missing
        if (ti.getColumn("conceptid") == null || ti.getColumn("qcstate") == null)
            return null;

        UserSchema us = ti.getUserSchema();
        Container ehrContainer = us == null ? null : EHRService.get().getEHRStudyContainer(us.getContainer());
        if (ehrContainer == null)
            return null;

        String birthTable = getDatasetStorageTableName(ehrContainer, "birth");
        String pregnancyTable = getDatasetStorageTableName(ehrContainer, "pregnancy");
        if (birthTable == null || pregnancyTable == null)
            return null;

        String alias = ExprColumn.STR_TABLE_ALIAS;
        String isFalse = ti.getSqlDialect().getBooleanFALSE();

        // ConceptId is globally unique, so the subqueries need no container filter
        return isPublicSql(alias, isFalse) +
                " AND NOT EXISTS (SELECT 1 FROM studydataset." + birthTable + " b WHERE b.conceptid = " + alias + ".conceptid AND " + isPublicSql("b", isFalse) + ")" +
                " AND NOT EXISTS (SELECT 1 FROM studydataset." + pregnancyTable + " p WHERE p.conceptid = " + alias + ".conceptid AND " + isPublicSql("p", isFalse) + ")";
    }

    private void addConceptionDaysCol(AbstractTableInfo ti)
    {
        String name = "conceptionDays";
        if (ti.getColumn(name) != null || ti.getColumn("date") == null)
            return;

        String isOpen = openConceptionSql(ti);
        if (isOpen == null)
            return;

        // The stored date carries a time, so truncate it: differencing it against midnight today otherwise leaves a
        // conception entered today a fraction of a day in the future, which the dialect's rounding cast turns into -1.
        // Cast back to a timestamp because date minus date is an integer in postgres, which EXTRACT(EPOCH) rejects.
        SqlDialect dialect = ti.getSqlDialect();
        String conceptionDay = "CAST(" + dialect.getDateTimeToDateCast(ExprColumn.STR_TABLE_ALIAS + ".date") + " AS " + dialect.getDefaultDateTimeDataType() + ")";
        String elapsed = dialect.getDateDiff(Calendar.DATE, "{fn curdate()}", conceptionDay);

        // Null once a birth or pregnancy outcome claims the conception: the count otherwise keeps climbing and reads as
        // a gestation age on a record that closed years ago.
        SQLFragment sql = new SQLFragment("(CASE WHEN (" + isOpen + ") THEN " + elapsed + " END)");
        ExprColumn col = new ExprColumn(ti, name, sql, JdbcType.INTEGER, ti.getColumn("date"), ti.getColumn("conceptid"), ti.getColumn("qcstate"));
        col.setLabel("Conception Days");
        col.setDescription("Days elapsed from the conception date to today, until a birth or pregnancy outcome claims the conception.");
        ti.addColumn(col);

        // Customizers run after the query XML column reorder, so listing conceptionDays there does nothing and it lands last
        List<FieldKey> visible = new ArrayList<>(ti.getDefaultVisibleColumns());
        visible.remove(col.getFieldKey());
        int dateIndex = visible.indexOf(FieldKey.fromParts("date"));
        visible.add(dateIndex < 0 ? visible.size() : dateIndex + 1, col.getFieldKey());
        ti.setDefaultVisibleColumns(visible);
    }

    // A null QCState means none was assigned, which LabKey treats as visible, so only an explicitly non-public state hides a row
    private String isPublicSql(String tableAlias, String isFalse)
    {
        return "NOT EXISTS (SELECT 1 FROM core.datastates ds WHERE ds.rowid = " + tableAlias + ".qcstate AND ds.publicdata = " + isFalse + ")";
    }

    private String getDatasetStorageTableName(Container c, String datasetName)
    {
        StudyService studyService = StudyService.get();
        if (studyService == null)
            return null;

        Dataset dataset = studyService.getDataset(c, studyService.getDatasetIdByName(c, datasetName));
        return dataset != null && dataset.getDomain() != null ? dataset.getDomain().getStorageTableName() : null;
    }

    public void doSharedCustomization(AbstractTableInfo ti)
    {
        for (var col : ti.getMutableColumns())
        {
            if ("species".equalsIgnoreCase(col.getName()) && null == col.getFk())
            {
                UserSchema us = getEHRUserSchema(ti, "ehr_lookups");
                col.setLabel("Species");
                col.setFk(new QueryForeignKey(ti.getUserSchema(), ti.getContainerFilter(), us, null, "species_codes", "code", "common_name"));
            }
            if ("protocol".equalsIgnoreCase(col.getName()) && null == col.getFk() && !"protocol".equalsIgnoreCase(ti.getName()))
            {
                UserSchema us = getEHRUserSchema(ti, "ehr");
                col.setLabel("Protocol");
                col.setFk(new QueryForeignKey(ti.getUserSchema(), ti.getContainerFilter(), us, null, "protocol", "protocol", "title"));
            }
            if ("gender".equalsIgnoreCase(col.getName()) && null == col.getFk())
            {
                UserSchema us = getEHRUserSchema(ti, "ehr_lookups");
                col.setLabel("Gender");
                col.setFk(new QueryForeignKey(ti.getUserSchema(), ti.getContainerFilter(), us, null, "gender_codes", "code", "meaning"));
            }
            if ("cage".equalsIgnoreCase(col.getName()) && !ti.getName().equalsIgnoreCase("cage"))
            {
                UserSchema us = getEHRUserSchema(ti, "ehr_lookups");
                col.setLabel("Cage");
                col.setFk(new QueryForeignKey(ti.getUserSchema(), ti.getContainerFilter(), us, null, "cage", "location", "cage"));
                col.setURL(StringExpressionFactory.createURL("/nbri_ehr/cageDetails.view?room=${cage/room}&cage=${cage}"));
                col.setFacetingBehaviorType(FacetingBehaviorType.AUTOMATIC);
            }
            if ("room".equalsIgnoreCase(col.getName()) && !ti.getName().equalsIgnoreCase("rooms"))
            {
                UserSchema us = getEHRUserSchema(ti, "ehr_lookups");
                col.setLabel("Room");
                col.setFk(new QueryForeignKey(ti.getUserSchema(), ti.getContainerFilter(), us, null, "rooms", "room", "room"));
                col.setURL(StringExpressionFactory.createURL("/nbri_ehr/cageDetails.view?room=${room}"));
            }
            if ("building".equalsIgnoreCase(col.getName()) && !ti.getName().equalsIgnoreCase("buildings"))
            {
                UserSchema us = getEHRUserSchema(ti, "ehr_lookups");
                col.setLabel("Building");
                col.setFk(new QueryForeignKey(ti.getUserSchema(), ti.getContainerFilter(), us, null, "buildings", "name", "description"));
            }
            if ("floor".equalsIgnoreCase(col.getName()) && !ti.getName().equalsIgnoreCase("floors"))
            {
                UserSchema us = getEHRUserSchema(ti, "ehr_lookups");
                col.setLabel("Floor");
                col.setFk(new QueryForeignKey(ti.getUserSchema(), ti.getContainerFilter(), us, null, "floors", "floor", "name"));
            }
            if ("area".equalsIgnoreCase(col.getName()) && !ti.getName().equalsIgnoreCase("areas"))
            {
                UserSchema us = getEHRUserSchema(ti, "ehr_lookups");
                col.setLabel("Area");
                col.setFk(new QueryForeignKey(ti.getUserSchema(), ti.getContainerFilter(), us, null, "areas", "area", "description"));
            }
            if ("remark".equalsIgnoreCase(col.getName()) && null == col.getFk() && !ti.getName().equalsIgnoreCase("pairings"))
            {
                col.setLabel("Remark");
            }
            if ("description".equalsIgnoreCase(col.getName()) && null == col.getFk())
            {
                col.setLabel("Description");
            }
            if ("units".equalsIgnoreCase(col.getName()) && null == col.getFk())
            {
                UserSchema us = getEHRUserSchema(ti, "ehr_lookups");
                col.setLabel("Units");
                col.setFk(new QueryForeignKey(ti.getUserSchema(), ti.getContainerFilter(), us, null, "numeric_unit", "value", "title"));
            }
            if ("performedby".equalsIgnoreCase(col.getName()))
            {
                col.setLabel("Performed By");

                UserSchema us = getEHRUserSchema(ti, "core");
                if (us != null)
                {
                    col.setFk(new QueryForeignKey(QueryForeignKey.from(us, ti.getContainerFilter())
                            .table("users")
                            .key("UserId")
                            .display("DisplayName")));
                }
            }
            if ("orderedby".equalsIgnoreCase(col.getName()))
            {
                    col.setLabel("Ordered By");
                    UserSchema us = getEHRUserSchema(ti, "ehr_lookups");
                    if (us != null)
                    {
                        col.setFk(new QueryForeignKey(QueryForeignKey.from(us, ti.getContainerFilter())
                                .table("veterinarians")
                                .key("UserId")
                                .display("DisplayName")));
                    }
            }
            if ("endTreatmentOrderedBy".equalsIgnoreCase(col.getName()))
            {
                col.setLabel("End Treatment Ordered By");
                UserSchema us = getEHRUserSchema(ti, "ehr_lookups");
                if (us != null)
                {
                    col.setFk(new QueryForeignKey(QueryForeignKey.from(us, ti.getContainerFilter())
                            .table("veterinarians")
                            .key("UserId")
                            .display("DisplayName")));
                }
            }
            if ("taskid".equalsIgnoreCase(col.getName()))
            {
                col.setURL(DetailsURL.fromString("/ehr/dataEntryFormDetails.view?formType=${taskid/formtype}&taskId=${taskid}"));
            }
            if ("container".equalsIgnoreCase(col.getName()))
            {
                col.setHidden(true);
            }
            if ("enddate".equalsIgnoreCase(col.getName()) && !ti.getName().equals("encounters"))
            {
                col.setFormat("DateTime");
            }
            if ("reviewdate".equalsIgnoreCase(col.getName()))
            {
                col.setFormat("DateTime");
            }
            if ("caseid".equalsIgnoreCase(col.getName()))
            {
                col.setLabel("Case");
                if (col.getFk() == null)
                {
                    UserSchema us = getEHRUserSchema(ti, "study");
                    if (us != null)
                        col.setFk(new QueryForeignKey(us, null, "cases", "objectid", "category"));
                }
            }
        }
    }

    private void ensureSortColumn(AbstractTableInfo ti, ColumnInfo baseColumn)
    {
        String sortName = baseColumn.getName() + "_sortValue";
        if (ti.getColumn(sortName, false) == null)
        {
            AliasedColumn sortCol = new AliasedColumn(ti, sortName, baseColumn);
            sortCol.setKeyField(false);
            sortCol.setHidden(true);
            sortCol.setCalculated(true);
            sortCol.setUserEditable(false);
            sortCol.setNullable(true);
            sortCol.setPropertyURI(sortCol.getPropertyURI() + "_sortValue");
            sortCol.setRequired(false);
            sortCol.setShownInDetailsView(false);
            sortCol.setShownInInsertView(false);
            sortCol.setShownInUpdateView(false);
            sortCol.setLabel(baseColumn.getLabel() + " - Sort Field");
            ti.addColumn(sortCol);
        }
    }

    private void customizeHousingTable(AbstractTableInfo ti)
    {
        // ehr_lookups.cage is unique on (Container, Location), so the cage subqueries below must be container-scoped;
        // a second EHR folder defining the same location would otherwise make them return multiple rows.
        Container lookupContainer = EHRService.get().getEHRStudyContainer(ti.getUserSchema().getContainer());
        if (lookupContainer == null)
            lookupContainer = ti.getUserSchema().getContainer(); // as DefaultEHRCustomizer does

        if (ti.getColumn("room") == null && ti.getColumn("cage") != null)
        {
            SQLFragment roomSql = new SQLFragment("(SELECT room FROM ehr_lookups.cage WHERE Container = ? AND location = " + ExprColumn.STR_TABLE_ALIAS + ".cage)", lookupContainer);
            ExprColumn roomCol = new ExprColumn(ti, "room", roomSql, JdbcType.VARCHAR, ti.getColumn("cage"));
            ti.addColumn(roomCol);

            ensureSortColumn(ti, ti.getColumn("room"));
        }
        if (ti.getColumn("daysInRoom") == null)
        {
            TableInfo realTable = getRealTable(ti);
            if (realTable != null && realTable.getColumn("participantid") != null && realTable.getColumn("date") != null && realTable.getColumn("enddate") != null)
            {
                SQLFragment roomSql = new SQLFragment(realTable.getSqlDialect().getDateDiff(Calendar.DATE, "{fn curdate()}", "COALESCE((SELECT max(h2.enddate) as d FROM " + realTable.getSelectName() + " h2 LEFT JOIN ehr_lookups.cage cg ON h2.cage = cg.location AND cg.Container = ? " +
                        "WHERE h2.enddate IS NOT NULL AND h2.enddate <= " + ExprColumn.STR_TABLE_ALIAS + ".date AND h2.participantid = " + ExprColumn.STR_TABLE_ALIAS + ".participantid AND cg.room != (SELECT room FROM ehr_lookups.cage WHERE Container = ? AND location = " + ExprColumn.STR_TABLE_ALIAS + ".cage)), " + ExprColumn.STR_TABLE_ALIAS + ".date)"), lookupContainer, lookupContainer);
                ExprColumn roomCol = new ExprColumn(ti, "daysInRoom", roomSql, JdbcType.INTEGER, realTable.getColumn("participantid"), realTable.getColumn("date"), realTable.getColumn("enddate"));
                roomCol.setLabel("Days In Room");
                ti.addColumn(roomCol);

            }
        }

        if (ti.getColumn("previousLocation") == null)
        {
            UserSchema us = getUserSchema(ti, "study");
            if (us != null)
            {
                ColumnInfo lsidCol = ti.getColumn("lsid");
                var col = ti.addColumn(new WrappedColumn(lsidCol, "previousLocation"));
                col.setLabel("Previous Location");
                col.setUserEditable(false);
                col.setIsUnselectable(true);
                col.setFk(new QueryForeignKey(QueryForeignKey.from(us, ti.getContainerFilter())
                        .table("housingPreviousLocation")
                        .key("lsid")
                        .display("location")));
            }
        }
    }

    private void customizeAnimalTable(AbstractTableInfo ds)
    {
        UserSchema us = getUserSchema(ds, "study");

        if (us == null)
        {
            return;
        }

        if (ds.getColumn("parents") == null)
        {
            var col = getWrappedCol(us, ds, "parents", "demographicsParents", "Id", "Id");
            col.setLabel("Parents");
            ds.addColumn(col);
        }
        if (ds.getColumn("totalOffspring") == null)
        {
            var col15 = getWrappedCol(us, ds, "totalOffspring", "demographicsTotalOffspring", "Id", "Id");
            col15.setLabel("Number of Offspring");
            col15.setDescription("Shows the total offspring of each animal");
            ds.addColumn(col15);
        }
        if (ds.getColumn("flags") == null)
        {
            var col = getWrappedCol(us, ds, "Flags", "demographicsActiveFlags", "Id", "Id");
            col.setLabel("Active Flags");
            col.setURL(DetailsURL.fromString("/query/executeQuery.view?schemaName=ehr_lookups&queryName=flag_values&query.Id~eq=${Id}", ds.getContainerContext()));
            ds.addColumn(col);
        }
        if (ds.getColumn("demographicsActiveProtocolAssignment") == null)
        {
            var protAssignment = getWrappedCol(us, ds, "activeProtocolAssignments", "demographicsActiveProtocolAssignment", "Id", "Id");
            protAssignment.setLabel("Active Protocol Assignments");
            protAssignment.setDescription("Shows all protocols to which the animal is actively assigned on the current date");
            ds.addColumn(protAssignment);
        }
        if (ds.getColumn("demographicsActiveProjectAssignment") == null)
        {
            var prjAssignment = getWrappedCol(us, ds, "activeProjectAssignments", "demographicsActiveProjectAssignment", "Id", "Id");
            prjAssignment.setLabel("Active Project Assignments");
            prjAssignment.setDescription("Shows all project to which the animal is actively assigned on the current date");
            ds.addColumn(prjAssignment);
        }
        if (ds.getColumn("activeAnimalGroups") == null)
        {
            var activeGroups = getWrappedCol(us, ds, "activeAnimalGroups", "demographicsActiveAnimalGroups", "Id", "Id");
            activeGroups.setLabel("Animal Groups - Active");
            activeGroups.setDescription("Displays the animal groups to which this animal currently belongs");
            ds.addColumn(activeGroups);
        }
        if (ds.getColumn("animalGroupsPivoted") == null)
        {
            var groupsPivoted = getWrappedCol(us, ds, "animalGroupsPivoted", "animalGroupsPivoted", "Id", "Id");
            groupsPivoted.setLabel("Active Group Summary");
            groupsPivoted.setHidden(true);
            groupsPivoted.setDescription("Displays the active groups for each animal");
            ds.addColumn(groupsPivoted);
        }
        if (ds.getColumn("alias") == null)
        {
            var col = getWrappedCol(us, ds, "alias", "demographicsAliases", "Id", "Id");
            col.setLabel("Alias");
            ds.addColumn(col);
        }
        if (ds.getColumn("lastProtocol") == null)
        {
            var col = getWrappedCol(us, ds, "lastProtocol", "demographicsLastProtocol", "Id", "Id");
            col.setLabel("Assignment - Final Protocol");
            col.setDescription("This calculates the final protocol assignment for the animal.  This is distinct from active protocol assignment because it will return a protocol assignment for dead animals");
            ds.addColumn(col);
        }
        if (ds.getColumn("lastProject") == null)
        {
            var col = getWrappedCol(us, ds, "lastProject", "demographicsLastProject", "Id", "Id");
            col.setLabel("Assignment - Final Project");
            col.setDescription("This calculates the final project assignment for the animal.  This is distinct from active project assignment because it will return a project assignment for dead animals");
            ds.addColumn(col);
        }
        if (ds.getColumn("mostRecentBCS") == null)
        {
            var col = getWrappedCol(us, ds, "mostRecentBCS", "demographicsMostRecentBCS", "Id", "Id");
            col.setLabel("Body Condition Score");
            col.setDescription("Calculates the most recent BCS for each animal");
            ds.addColumn(col);
        }
    }

    private void customizeProtocolTable(AbstractTableInfo ti)
    {
        var descriptionCol = ti.getMutableColumn("description");
        if (null != descriptionCol)
            descriptionCol.setDisplayColumnFactory(new HtmlDisplayColumnFactory());

        // replaces maxAnimals, which is a single number with no species
        UserSchema us = ti.getUserSchema();
        if (us != null && ti.getColumn("allowedAnimals") == null && ti.getColumn("protocol") != null)
        {
            WrappedColumn col = new WrappedColumn(ti.getColumn("protocol"), "allowedAnimals");
            col.setLabel("Current Animals Allowed");
            col.setDescription("Animals allowed by the amendment currently in effect; expand for the per-species counts");
            col.setReadOnly(true);
            col.setUserEditable(false);
            col.setFk(new QueryForeignKey(QueryForeignKey.from(us, ti.getContainerFilter())
                    .table("protocolAllowedAnimals")
                    .key("protocol")
                    .display("totalAllowed")));
            ti.addColumn(col);
        }
        if (us != null && ti.getColumn("assignedAnimals") == null && ti.getColumn("protocol") != null)
        {
            WrappedColumn col = new WrappedColumn(ti.getColumn("protocol"), "assignedAnimals");
            col.setLabel("Historical Animals Assigned");
            col.setDescription("Distinct animals ever assigned to the protocol; expand for the per-species counts");
            col.setReadOnly(true);
            col.setUserEditable(false);
            col.setFk(new QueryForeignKey(QueryForeignKey.from(us, ti.getContainerFilter())
                    .table("protocolAssignedAnimals")
                    .key("protocol")
                    .display("totalAssigned")));
            ti.addColumn(col);
        }
    }

    private void customizeProtocolExemptions(AbstractTableInfo ti)
    {
        // ehr's coalescedProtocol falls back to the row's project's protocol; exemptions here are keyed on protocol alone
        if (ti.getMutableColumn("coalescedProtocol") instanceof ExprColumn col)
            col.setValueSQL(new SQLFragment().append(ExprColumn.STR_TABLE_ALIAS).append(".protocol"));
    }

    private MutableColumnInfo getWrappedCol(UserSchema us, AbstractTableInfo ds, String name, String queryName, String colName, String targetCol)
    {

        WrappedColumn col = new WrappedColumn(ds.getColumn(colName), name);
        col.setReadOnly(true);
        col.setIsUnselectable(true);
        col.setUserEditable(false);
        col.setFk(new QueryForeignKey(QueryForeignKey.from(us, ds.getContainerFilter())
                .table(queryName)
                .key(targetCol)
                .display(targetCol)));

        return col;
    }

    private TableInfo getRealTable(TableInfo targetTable)
    {
        TableInfo realTable = null;
        if (targetTable instanceof FilteredTable)
        {
            if (targetTable instanceof DatasetTable)
            {
                Domain domain = targetTable.getDomain();
                if (domain != null)
                {
                    realTable = StorageProvisioner.createTableInfo(domain);
                }
            }
            else if (targetTable.getSchema() != null)
            {
                realTable = targetTable.getSchema().getTable(targetTable.getName());
            }
        }
        return realTable;
    }

    private void customizeTreatmentOrder(AbstractTableInfo ti)
    {
        if (ti.getColumn("isOpen") == null && ti.getColumn("enddate") != null)
        {
            SQLFragment sql = new SQLFragment("(CASE " +
                    " WHEN (" + ExprColumn.STR_TABLE_ALIAS + ".enddate IS NOT NULL AND " + ExprColumn.STR_TABLE_ALIAS + ".enddate <= {fn curdate()}) THEN " + ti.getSqlDialect().getBooleanFALSE() +
                    " ELSE " + ti.getSqlDialect().getBooleanTRUE() + " END)");

            ExprColumn col = new ExprColumn(ti, "isOpen", sql, JdbcType.BOOLEAN, ti.getColumn("enddate"));
            col.setLabel("Is Open");
            ti.addColumn(col);
        }

        if (ti.getColumn("treatmentRecord") == null && ti.getColumn("objectid") != null)
        {
            WrappedColumn col = new WrappedColumn(ti.getColumn("objectid"), "treatmentRecord");
            col.setLabel("Record Treatment");
            col.setDisplayColumnFactory(TreatmentLinkDisplayColumnFactory.forOrder(RECORD_TREATMENT));
            ti.addColumn(col);
        }
    }

    private void customizeTreatmentSchedule(AbstractTableInfo ti)
    {
        if (ti.getColumn("treatmentRecord") == null && ti.getColumn("objectid") != null)
        {
            WrappedColumn col = new WrappedColumn(ti.getColumn("objectid"), "treatmentRecord");
            col.setLabel("Record Treatment");
            col.setDisplayColumnFactory(TreatmentLinkDisplayColumnFactory.forSchedule(RECORD_TREATMENT));
            ti.addColumn(col);
        }
    }

    private void customizeProcedureOrder(AbstractTableInfo ti)
    {
        if (ti.getColumn("procedureRecord") == null && ti.getColumn("objectid") != null)
        {
            WrappedColumn col = new WrappedColumn(ti.getColumn("objectid"), "procedureRecord");
            col.setLabel("Record Procedure");
            col.setDisplayColumnFactory(new DisplayColumnFactory() {

                @Override
                public DisplayColumn createRenderer(final ColumnInfo colInfo)
                {
                    return new DataColumn(colInfo){

                        @Override
                        public void renderGridCellContents(RenderContext ctx, HtmlWriter out)
                        {
                            String objectid = (String)getBoundColumn().getValue(ctx);
                            String caseid = (String)ctx.get("caseid");
                            ActionURL url = new ActionURL("ehr", "dataEntryForm", ti.getUserSchema().getContainer());
                            if (!ti.getUserSchema().getContainer().hasPermission(ti.getUserSchema().getUser(), EHRClinicalEntryPermission.class))
                                return;

                            if (caseid != null)
                            {
                                url.addParameter("formType", "Clinical Rounds");
                                url.addParameter("caseid", caseid);
                            }
                            else
                            {
                                url.addParameter("formType", "Bulk Clinical Entry");
                            }

                            url.addParameter("prcOrderId", objectid);

                            String returnUrl = new ActionURL("ehr", "animalHistory", ti.getUserSchema().getContainer()) + "#inputType:none&showReport:0&activeReport:prcSchedule";
                            url.addParameter("returnUrl", returnUrl);

                            out.write(LinkBuilder.labkeyLink("Record Procedure", url).target("_blank"));
                        }

                        @Override
                        public void addQueryFieldKeys(Set<FieldKey> keys)
                        {
                            super.addQueryFieldKeys(keys);
                            keys.add(getBoundColumn().getFieldKey());
                            keys.add(FieldKey.fromString("caseid"));
                        }

                        @Override
                        public boolean isSortable()
                        {
                            return false;
                        }

                        @Override
                        public boolean isFilterable()
                        {
                            return false;
                        }

                        @Override
                        public boolean isEditable()
                        {
                            return false;
                        }
                    };
                }
            });
            ti.addColumn(col);
        }
    }

    private void customizeObservationSchedule(AbstractTableInfo ti)
    {
        if (ti.getColumn("observationList") == null )
        {
            WrappedColumn col = new WrappedColumn(ti.getColumn("observations"), "observationList");
            col.setLabel("Observations");
            col.setDisplayColumnFactory(colInfo -> new DataColumn(colInfo)
            {
                @Override
                public void renderGridCellContents(RenderContext ctx, HtmlWriter out)
                {
                    String status = (String) getBoundColumn().getValue(ctx);
                    String stat = null;
                    if (status != null)
                    {
                        Set<String> dailies = new HashSet<>();
                        Set<String> sib = new HashSet<>();
                        Set<String> nonDailies = new HashSet<>();
                        String[] sts = status.split(";");

                        for (String st : sts)
                        {
                            if (NBRI_EHRManager.DAILY_CLINICAL_OBS.contains(st))
                            {
                                dailies.add(st);
                            }
                            else if (NBRI_EHRManager.SIB_OBS.contains(st))
                            {
                                sib.add(st);
                            }
                            else
                            {
                                nonDailies.add(st);
                            }
                        }

                        // Compress to daily clinical observations
                        if (dailies.size() == NBRI_EHRManager.DAILY_CLINICAL_OBS.size())
                        {
                            stat = NBRI_EHRManager.DAILY_CLINICAL_OBS_TITLE;
                        }
                        else if (!dailies.isEmpty())
                        {
                            stat = String.join("; ", dailies);
                        }

                        // Compress to SIB observations
                        if (sib.size() == NBRI_EHRManager.SIB_OBS.size())
                        {
                            if (stat == null)
                            {
                                stat = NBRI_EHRManager.SIB_OBS_TITLE;
                            }
                            else
                            {
                                stat += "; " + NBRI_EHRManager.SIB_OBS_TITLE;
                            }
                        }
                        else if (!sib.isEmpty())
                        {
                            if (stat == null)
                            {
                                stat = String.join("; ", sib);
                            }
                            else
                            {
                                stat += "; " + String.join("; ", sib);
                            }
                        }

                        // Add list of the rest of the observations
                        if (!nonDailies.isEmpty())
                        {
                            if (stat == null)
                            {
                                stat = String.join("; ", nonDailies);
                            }
                            else
                            {
                                stat += "; " + String.join("; ", nonDailies);
                            }
                        }

                        if (stat == null)
                        {
                            stat = status;
                        }
                    }

                    out.write(stat);
                }
            });
            ti.addColumn(col);
        }

        if (ti.getColumn("observationRecord") == null )
        {
            WrappedColumn col = new WrappedColumn(ti.getColumn("taskids"), "observationRecord");
            col.setLabel("Record Observations");
            col.setDisplayColumnFactory(new DisplayColumnFactory() {
                @Override
                public DisplayColumn createRenderer(final ColumnInfo colInfo)
                {
                    return new DataColumn(colInfo){

                        @Override
                        public void renderGridCellContents(RenderContext ctx, HtmlWriter out)
                        {
                            String taskids = (String)getBoundColumn().getValue(ctx);
                            Date date = (Date)ctx.get("scheduledDate");
                            String observationList = (String)ctx.get("observationList");
                            String id = (String)ctx.get("id");

                            ActionURL url = new ActionURL("ehr", "dataEntryForm", ti.getUserSchema().getContainer());
                            if (!ti.getUserSchema().getContainer().hasPermission(ti.getUserSchema().getUser(), EHRClinicalEntryPermission.class))
                                return;

                            url.addParameter("formType", NBRIClinicalObservationsFormType.NAME);
                            url.addParameter("id", id);
                            url.addParameter("scheduledDate", date.toString());
                            url.addParameter("obsTask", taskids);
                            url.addParameter("observations", observationList);
                            String returnUrl = new ActionURL("ehr", "animalHistory", ti.getUserSchema().getContainer()) + "#inputType:none&showReport:0&activeReport:observationSchedule";
                            url.addParameter("returnUrl", returnUrl);

                            out.write(LinkBuilder.labkeyLink("Record Observations", url).target("_blank"));
                        }

                        @Override
                        public void addQueryFieldKeys(Set<FieldKey> keys)
                        {
                            super.addQueryFieldKeys(keys);
                            keys.add(getBoundColumn().getFieldKey());
                            keys.add(FieldKey.fromString("taskid"));
                            keys.add(FieldKey.fromString("id"));
                            keys.add(FieldKey.fromString("observationList"));
                            keys.add(FieldKey.fromString("scheduledDate"));
                        }

                        @Override
                        public boolean isSortable()
                        {
                            return false;
                        }

                        @Override
                        public boolean isFilterable()
                        {
                            return false;
                        }

                        @Override
                        public boolean isEditable()
                        {
                            return false;
                        }
                    };

                }
            });
            ti.addColumn(col);
        }

        if (ti.getColumn("observationStatus") == null )
        {
            WrappedColumn col = new WrappedColumn(ti.getColumn("status"), "observationStatus");
            col.setLabel("Status");
            col.setDisplayColumnFactory(new DisplayColumnFactory()
            {

                @Override
                public DisplayColumn createRenderer(final ColumnInfo colInfo)
                {
                    return new DataColumn(colInfo)
                    {

                        @Override
                        public void renderGridCellContents(RenderContext ctx, HtmlWriter out)
                        {
                            String status = (String) getBoundColumn().getValue(ctx);
                            BigDecimal obsCount = (BigDecimal)ctx.get("obsCount");
                            String stat = "";
                            if (status != null)
                            {
                                String[] sts = status.split(";");

                                // Right now we're only putting any status if all the observations for this row have a status
                                if (obsCount.intValue() == sts.length)
                                {
                                    for (String st : sts)
                                    {
                                        if ("Completed".equals(stat) || stat.isEmpty())
                                        {
                                            stat = st;
                                        }
                                    }
                                }
                            }

                            out.write(stat);
                        }

                        @Override
                        public void addQueryFieldKeys(Set<FieldKey> keys)
                        {
                            super.addQueryFieldKeys(keys);
                            keys.add(getBoundColumn().getFieldKey());
                            keys.add(FieldKey.fromString("obsCount"));
                        }
                    };
                }
            });
            ti.addColumn(col);
        }
    }
}
