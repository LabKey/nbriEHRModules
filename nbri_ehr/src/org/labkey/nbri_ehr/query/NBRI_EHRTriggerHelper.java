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
package org.labkey.nbri_ehr.query;

import org.apache.commons.lang3.StringUtils;
import org.apache.commons.lang3.mutable.Mutable;
import org.apache.commons.lang3.mutable.MutableBoolean;
import org.apache.commons.lang3.mutable.MutableObject;
import org.apache.commons.lang3.time.DateUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.labkey.api.collections.CaseInsensitiveHashMap;
import org.labkey.api.collections.CaseInsensitiveHashSet;
import org.labkey.api.data.ColumnInfo;
import org.labkey.api.data.CompareType;
import org.labkey.api.data.Container;
import org.labkey.api.data.ContainerManager;
import org.labkey.api.data.ConvertHelper;
import org.labkey.api.data.DbScope;
import org.labkey.api.data.Results;
import org.labkey.api.data.ResultsImpl;
import org.labkey.api.data.SQLFragment;
import org.labkey.api.data.SimpleFilter;
import org.labkey.api.data.SqlExecutor;
import org.labkey.api.data.Sort;
import org.labkey.api.data.TableInfo;
import org.labkey.api.data.TableSelector;
import org.labkey.api.ehr.EHRDemographicsService;
import org.labkey.api.ehr.EHRService;
import org.labkey.api.ehr.demographics.AnimalRecord;
import org.labkey.api.ehr.notification.AbstractEHRNotification;
import org.labkey.api.ehr.security.EHRVeterinarianPermission;
import org.labkey.api.ldk.notification.EmailLinks;
import org.labkey.api.ldk.notification.NotificationService;
import org.labkey.api.query.BatchValidationException;
import org.labkey.api.query.DuplicateKeyException;
import org.labkey.api.query.FieldKey;
import org.labkey.api.query.InvalidKeyException;
import org.labkey.api.query.QueryService;
import org.labkey.api.query.QueryUpdateService;
import org.labkey.api.query.QueryUpdateServiceException;
import org.labkey.api.query.RuntimeValidationException;
import org.labkey.api.query.UserSchema;
import org.labkey.api.security.User;
import org.labkey.api.security.UserManager;
import org.labkey.api.security.UserPrincipal;
import org.labkey.api.settings.LookAndFeelProperties;
import org.labkey.api.exp.api.StorageProvisioner;
import org.labkey.api.study.Dataset;
import org.labkey.api.study.Study;
import org.labkey.api.study.StudyService;
import org.labkey.api.util.DOM.Renderable;
import org.labkey.api.util.GUID;
import org.labkey.api.util.HtmlString;
import org.labkey.api.util.JobRunner;
import org.labkey.api.util.PageFlowUtil;
import org.labkey.api.view.ActionURL;
import org.labkey.nbri_ehr.NBRI_EHRManager;
import org.labkey.nbri_ehr.NBRI_EHRSchema;
import org.labkey.nbri_ehr.dataentry.form.NBRIClinicalObservationsFormType;
import org.labkey.nbri_ehr.dataentry.form.NBRINecropsyBaseFormType;
import org.labkey.nbri_ehr.notification.NBRIClinicalMoveNotification;
import org.labkey.nbri_ehr.notification.NBRIDailyHealthUrgentNotification;
import org.labkey.nbri_ehr.notification.NBRIDeathNotification;
import org.labkey.nbri_ehr.notification.NBRINecropsyRequestNotification;
import org.labkey.nbri_ehr.notification.NBRIPregnancyOutcomeNotification;
import org.labkey.nbri_ehr.notification.NotificationHelper;
import org.labkey.nbri_ehr.notification.TriggerScriptNotification;
import org.labkey.nbri_ehr.table.NBRI_EHRSharedDatasetTrigger;

import java.sql.SQLException;
import java.text.SimpleDateFormat;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.labkey.api.util.DOM.A;
import static org.labkey.api.util.DOM.Attribute.href;
import static org.labkey.api.util.DOM.Attribute.style;
import static org.labkey.api.util.DOM.BR;
import static org.labkey.api.util.DOM.TABLE;
import static org.labkey.api.util.DOM.TR;
import static org.labkey.api.util.DOM.at;
import static org.labkey.api.util.DOM.createHtmlFragment;

public class NBRI_EHRTriggerHelper
{
    private Container _container;
    private User _user;
    private static final Logger _log = LogManager.getLogger(NBRI_EHRTriggerHelper.class);

    // Orders whose end date a case close or reopen set in the keyed transaction; the case's form saves its stale copy of each one later in that transaction
    private static final Map<DbScope.Transaction, Set<String>> CASE_SET_ORDER_ENDS = Collections.synchronizedMap(new WeakHashMap<>());
    // Reference ranges by container and animal; lab_test_range.js clears it when the ranges change
    private static final Map<String, Map<String, Map<String, Object>>> LAB_RANGES = new ConcurrentHashMap<>();
    private final Map<String,Object> _cachedDrugFormulary = new HashMap<>();
    private final Map<String,String> _cachedObservationTypeCategories = new HashMap<>();

    // Maps an originating observation order's taskid to the task its scheduled observations are grouped under,
    // for the duration of a single save batch (the same helper instance is reused across rows in the batch).
    private final Map<String,String> _scheduledObsTaskMap = new HashMap<>();

    private final SimpleDateFormat _dateFormat;

    // Animals named in the occupancy error before it switches to a count.
    private static final int MAX_NAMED_ANIMALS = 10;
    private static final String NECROPSY_ALIAS_CATEGORY = "A";

    public NBRI_EHRTriggerHelper(int userId, String containerId)
    {
        _user = UserManager.getUser(userId);
        if (_user == null)
            throw new RuntimeException("User does not exist: " + userId);

        _container = ContainerManager.getForId(containerId);
        if (_container == null)
            throw new RuntimeException("Container does not exist: " + containerId);

        _dateFormat = new SimpleDateFormat(LookAndFeelProperties.getInstance(_container).getDefaultDateFormat());

    }

    public void clearLabResultCache()
    {
        LAB_RANGES.clear();
    }

    /** @return the animal's reference range ({@code ref_range_min}, {@code ref_range_max}) for the test, or null if none is defined */
    public @Nullable Map<String, Object> getLabResultsForId(String id, String test)
    {
        return LAB_RANGES.computeIfAbsent(_container.getId() + "|" + id, _ -> {
            TableInfo ti = getTableInfo("study", "labRangesById");
            SimpleFilter filter = new SimpleFilter(FieldKey.fromString("Id"), id);
            Map<String, Map<String, Object>> ranges = new HashMap<>();
            new TableSelector(ti, PageFlowUtil.set("Id", "test", "ref_range_min", "ref_range_max"), filter, null)
                    .forEachMap(r -> ranges.put((String) r.get("test"), r));
            return ranges;
        }).get(test);
    }

    private TableInfo getTableInfo(String schemaName, String queryName)
    {
        UserSchema us = QueryService.get().getUserSchema(_user, _container, schemaName);
        if (us == null)
            throw new IllegalArgumentException("Unable to find schema: " + schemaName);

        TableInfo ti = us.getTable(queryName);
        if (ti == null)
            throw new IllegalArgumentException("Unable to find table: " + schemaName + "." + queryName);

        return ti;
    }

    /** Extra context flag housing.js reads to let a birth's housing into a hold cage. */
    public static final String BIRTH_HOUSING_CONTEXT = "birthHousing";

    public Map<String, Object> getExtraContext()
    {
        Map<String, Object> map = new HashMap<>();
        map.put("quickValidation", true);
        map.put("generatedByServer", true);

        return map;
    }

    /** Post-commit, so the rebuild can't re-cache the values this transaction is replacing. */
    public void recalcCachedDemographicsAfterCommit(String schemaName, String queryName)
    {
        StudyService.get().getDatasetSchema().getScope().addCommitTask(
                () -> EHRDemographicsService.get().recalculateForAllIdsInCache(_container, schemaName, queryName, true),
                DbScope.CommitTaskOption.POSTCOMMIT);
    }

    public String createHousingRecord(String id, Map<String, Object> row, String formName) throws QueryUpdateServiceException, DuplicateKeyException, SQLException, BatchValidationException, InvalidKeyException
    {
        BatchValidationException errors = new BatchValidationException();
        Date date = ConvertHelper.convert(row.get("date"), Date.class);
        String location = ConvertHelper.convert(row.get("cage"), String.class);
        String reason = ConvertHelper.convert(row.get("reason"), String.class);
        Integer performedby = ConvertHelper.convert(row.get("performedby"), Integer.class);
        if (id == null || date == null || location == null)
            return "Attempting to create a housing record with no id, date, or location";

        boolean updateRecord = false;
        Date enddate = ConvertHelper.convert(row.get("enddate"), Date.class);

        //check for a pre-existing death record
        Date deathDate = new TableSelector(getTableInfo("study", "deaths"), Collections.singleton("date"), new SimpleFilter(FieldKey.fromString("Id"), id), null).getObject(Date.class);
        if (deathDate != null)
        {
            if (deathDate.before(date))
            {
                return "Attempting to create a housing record that starts after the death date: " + _dateFormat.format(date);
            }
            else if (enddate == null || enddate.after(deathDate))
            {
                enddate = deathDate;
            }
        }

        TableInfo ti = getTableInfo("study", "housing");

        String taskId = ConvertHelper.convert(row.get("taskid"), String.class);
        if (taskId == null)
            return "Attempting to create " + formName + " record with no taskid";

        // If updating an existing arrival record with housing info, check if the housing record should be closed
        if (enddate == null)
        {
            SimpleFilter nextFilter = new SimpleFilter(FieldKey.fromString("Id"), id);
            nextFilter.addCondition(FieldKey.fromString("date"), date, CompareType.DATE_GTE);
            nextFilter.addCondition(FieldKey.fromString("taskid"), taskId, CompareType.NEQ); // Don't include the current record
            TableSelector ts = new TableSelector(ti, PageFlowUtil.set("date"), nextFilter, new Sort("date"));
            List<Date> dates = ts.getArrayList(Date.class);
            if (!dates.isEmpty())
                enddate = dates.getFirst();
        }

        String qcstate = ConvertHelper.convert(row.get("qcstate"), String.class);
        if (qcstate == null)
            return "Attempting to create " + formName + " record with no qcstate";

        // If there is already a housing record for this task, update that record
        SimpleFilter filter = new SimpleFilter(FieldKey.fromString("Id"), id);
        filter.addCondition(FieldKey.fromString("taskid"), taskId);
        TableSelector ts = new TableSelector(ti, PageFlowUtil.set("lsid", "objectid"), filter, null);
        if (ts.exists())
            updateRecord = true;

        Map<String, Object> saveRow = new CaseInsensitiveHashMap<>();
        saveRow.put("Id", id);
        saveRow.put("date", date);
        saveRow.put("cage", location);
        saveRow.put("taskId", taskId);
        saveRow.put("qcstate", qcstate);
        saveRow.put("reason", reason);
        saveRow.put("performedby", performedby);
        if (updateRecord)
            saveRow.put("objectid", ts.getMap().get("objectid"));
        else
            saveRow.put("objectid", new GUID().toString());

        if (enddate != null)
            saveRow.put("enddate", enddate);

        List<Map<String, Object>> rows = new ArrayList<>();
        rows.add(saveRow);

        Map<String, Object> context = getExtraContext();
        // An infant is born where its dam is housed, which may be a hold cage she was allowed to stay in.
        if ("birth".equals(formName) && isHousedIn(ConvertHelper.convert(row.get("dam"), String.class), location, date))
            context.put(BIRTH_HOUSING_CONTEXT, true);

        if (updateRecord)
        {
            ti.getUpdateService().updateRows(_user, _container, rows, null, null, context);
        }
        else
        {
            ti.getUpdateService().insertRows(_user, _container, rows, errors, null, context);
        }

        if (errors.hasErrors())
            throw errors;

        return null;
    }

    public String saveBirthRecord(String id, Map<String, Object> row) throws QueryUpdateServiceException, DuplicateKeyException, SQLException, BatchValidationException, InvalidKeyException
    {
        Date date = ConvertHelper.convert(row.get("date"), Date.class);
        if (id == null || date == null)
            return "Attempting to create a birth record with no id or date";

        boolean updateRecord = false;

        //check for a pre-existing death record
        Date deathDate = new TableSelector(getTableInfo("study", "deaths"), Collections.singleton("date"), new SimpleFilter(FieldKey.fromString("Id"), id), null).getObject(Date.class);
        if (deathDate != null)
        {
            if (deathDate.before(date))
            {
                return "Attempting to create a birth record that starts after the death date: " + _dateFormat.format(date);
            }
        }

        String taskId = ConvertHelper.convert(row.get("taskid"), String.class);
        if (taskId == null) {
            return "Attempting to create a birth record with no taskid";
        }

        String qcstate = ConvertHelper.convert(row.get("qcstate"), String.class);
        if (qcstate == null) {
            return "Attempting to create a birth record with no qcstate";
        }

        Integer performedby = ConvertHelper.convert(row.get("performedby"), Integer.class);
        if (performedby == null) {
            return "Attempting to create a birth record with no performedby";
        }

        TableInfo ti = getTableInfo("study", "birth");

        // If there is already a housing record for this task, update that record
        SimpleFilter filter = new SimpleFilter(FieldKey.fromString("Id"), id);
        filter.addCondition(FieldKey.fromString("taskid"), taskId);
        TableSelector ts = new TableSelector(ti, PageFlowUtil.set("lsid", "objectid"), filter, null);
        if (ts.exists())
        {
            updateRecord = true;
        }

        Map<String, Object> saveRow = new CaseInsensitiveHashMap<>();
        saveRow.put("Id", id);
        saveRow.put("date", date);
        saveRow.put("taskId", taskId);
        saveRow.put("qcstate", qcstate);
        saveRow.put("performedby", performedby);
        if (updateRecord)
        {
            saveRow.put("objectid", ts.getMap().get("objectid"));
        }
        else
        {
            saveRow.put("objectid", new GUID().toString());
        }

        List<Map<String, Object>> rows = new ArrayList<>();
        rows.add(saveRow);
        BatchValidationException errors = new BatchValidationException();

        if (updateRecord)
        {
            ti.getUpdateService().updateRows(_user, _container, rows, null, null, getExtraContext());
        }
        else
        {
            ti.getUpdateService().insertRows(_user, _container, rows, errors, null, getExtraContext());
        }

        if (errors.hasErrors())
            throw errors;

        return null;
    }

    public boolean animalIdExists(String id)
    {
        TableInfo ti = getTableInfo("study", "demographics");
        SimpleFilter filter = new SimpleFilter(FieldKey.fromString("Id"), id);
        TableSelector ts = new TableSelector(ti, PageFlowUtil.set("lsid"), filter, null);
        return ts.exists();
    }

    /**
     * Null both when the animal has no demographics record and when it has one carrying no generation; birth.js treats
     * the two the same, so the caller never needs to tell them apart.
     */
    public Integer getGeneration(String id)
    {
        TableInfo ti = getTableInfo("study", "demographics");
        if (null == ti.getColumn("generation"))
            throw new IllegalStateException("The demographics dataset has no 'generation' column. Import the reference study to add it.");

        TableSelector ts = new TableSelector(ti, PageFlowUtil.set("generation"), new SimpleFilter(FieldKey.fromString("Id"), id), null);

        return ts.getObject(Integer.class);
    }

    public boolean birthExists(String id)
    {
        TableInfo ti = getTableInfo("study", "birth");
        if (ti != null)
        {
            SimpleFilter filter = new SimpleFilter(FieldKey.fromString("Id"), id);
            TableSelector ts = new TableSelector(ti, PageFlowUtil.set("lsid"), filter, null);
            return ts.exists();
        }
        return false;
    }

    public boolean deathExists(String id)
    {
        TableInfo ti = getTableInfo("study", "deaths");
        if (ti != null)
        {
            SimpleFilter filter = new SimpleFilter(FieldKey.fromString("Id"), id);
            TableSelector ts = new TableSelector(ti, PageFlowUtil.set("lsid"), filter, null);
            return ts.exists();
        }
        return false;
    }

    /**
     * Derives the denormalized birth/death values on study.demographics from the birth and deaths event records, which
     * are authoritative, and returns only the animals whose stored values disagree. The result is intended to be handed
     * straight to the shared trigger helper's updateDemographicsRecord(), so that lsid resolution and the demographics
     * cache recache stay in the single place that already handles them.
     * <p>
     * Only public (Completed) event records count, so a record still in data entry never overwrites a saved value.
     * <p>
     * calculated_status is deliberately absent from the result. It belongs to the shared status recalc, which owns the
     * death/departure/re-arrival precedence.
     * <p>
     * Note that a stored value is only ever cleared for death, by the AFTER_DELETE handler on study.deaths. There is no
     * equivalent handler on study.birth, so deleting a birth record leaves demographics.birth at its last known value
     * and this method will not heal it - a missing event record deliberately leaves the stored value alone.
     * <p>
     * Every lookup is set-based - one query per event dataset for the whole id list, not one per animal - because a
     * bulk save can pass hundreds of ids and per-animal SQL in a trigger exhausts the script's wall-clock budget.
     *
     * @param ids animals touched by the current save
     * @return rows ready for updateDemographicsRecord(); empty when nothing has drifted
     */
    public List<Map<String, Object>> computeDemographicsSync(List<String> ids)
    {
        // a JS array arrives as a Rhino NativeArray, whose inherited isEmpty() is always true; use size() instead
        //noinspection SizeReplaceableByIsEmpty
        if (ids == null || ids.size() == 0)
            return Collections.emptyList();

        Set<String> idSet = new HashSet<>(ids);

        Map<String, Date> births = getPublicEventDates("birth", idSet);
        Map<String, Date> deaths = getPublicEventDates("deaths", idSet);

        List<Map<String, Object>> updates = new ArrayList<>();

        TableInfo demographics = getTableInfo("study", "demographics");
        SimpleFilter filter = new SimpleFilter(FieldKey.fromString("Id"), idSet, CompareType.IN);
        TableSelector ts = new TableSelector(demographics, PageFlowUtil.set("Id", "birth", "death"), filter, null);

        for (Map<String, Object> current : ts.getMapCollection())
        {
            String id = (String)current.get("Id");
            Map<String, Object> update = new CaseInsensitiveHashMap<>();

            // A public event record always wins. A missing one is NOT evidence the stored value is wrong - ETL-loaded
            // and pre-dataset animals legitimately carry a date with no event row - so it leaves the value alone.
            Date birth = births.get(id);
            if (birth != null && differsByDay(birth, (Date)current.get("birth")))
                update.put("birth", birth);

            Date death = deaths.get(id);
            if (death != null && differsByDay(death, (Date)current.get("death")))
                update.put("death", death);

            if (!update.isEmpty())
            {
                update.put("Id", id);
                updates.add(update);
            }
        }

        if (!updates.isEmpty())
            _log.info("Demographics birth/death out of sync with event records for {} animal(s); updating", updates.size());

        return updates;
    }

    /** Most recent public event date per animal for a demographic event dataset, in a single query. */
    private Map<String, Date> getPublicEventDates(String queryName, Set<String> ids)
    {
        SimpleFilter filter = new SimpleFilter(FieldKey.fromString("Id"), ids, CompareType.IN);
        filter.addCondition(FieldKey.fromString("qcstate/publicdata"), true);

        Map<String, Date> ret = new HashMap<>();
        new TableSelector(getTableInfo("study", queryName), PageFlowUtil.set("Id", "date"), filter, null)
                .forEachMap(row -> {
                    String id = (String)row.get("Id");
                    Date date = ConvertHelper.convert(row.get("date"), Date.class);
                    // birth and deaths are demographic datasets (one row per animal), but tolerate duplicates from a
                    // legacy load by keeping the latest rather than picking arbitrarily.
                    if (date != null && (ret.get(id) == null || date.after(ret.get(id))))
                        ret.put(id, date);
                });

        return ret;
    }

    /**
     * Compares to day precision. Event dates are entered with the time stripped, but values that arrived by ETL or
     * predate that behavior can carry a time component; treating those as drift would rewrite the whole colony on the
     * first save.
     */
    private boolean differsByDay(Date a, Date b)
    {
        if (a == null || b == null)
            return !(a == null && b == null);

        return !DateUtils.isSameDay(a, b);
    }

    public boolean upsertWeightRecord(Map<String, Object> row) throws QueryUpdateServiceException, DuplicateKeyException, SQLException, BatchValidationException, InvalidKeyException
    {
        return upsertWeightRecord(row, true);
    }

    /**
     * When announceChanges is false, the nested weight trigger will not announce the modified id
     * (skipAnnounceChangedParticipants). Callers must mark study.weight as modified on the outer helper
     * (addTableModified) so the single announcement at trigger completion covers it.
     *
     * @return whether a weight record was written; false when there was nothing to record
     */
    public boolean upsertWeightRecord(Map<String, Object> row, boolean announceChanges) throws QueryUpdateServiceException, DuplicateKeyException, SQLException, BatchValidationException, InvalidKeyException
    {
        BatchValidationException errors = new BatchValidationException();
        Date date = ConvertHelper.convert(row.get("date"), Date.class);
        String taskId = ConvertHelper.convert(row.get("taskid"), String.class);

        TableInfo ti = getTableInfo("study", "weight");

        // If there is already a weight record for this task, update that record. A null taskid filter flips to
        // "taskid IS NULL" and would match unrelated historical weights, so task-less entry (e.g. a non-EHR bulk
        // import form) is insert-only.
        Map<String, Object> existingRecord = null;
        if (taskId != null)
        {
            SimpleFilter filter = new SimpleFilter(FieldKey.fromString("Id"), row.get("Id"));
            filter.addCondition(FieldKey.fromString("taskid"), taskId);
            TableSelector ts = new TableSelector(ti, PageFlowUtil.set("lsid", "objectid"), filter, null);
            existingRecord = ts.getMap();
        }

        Double weight = null;
        if (row.get("weight") != null)
        {
            weight = ConvertHelper.convert(row.get("weight"), Double.class);
        }

        Map<String, Object> context = getExtraContext();
        if (!announceChanges)
            context.put("skipAnnounceChangedParticipants", true);

        // Weight is optional, so with none entered there is nothing to record. Delete any record left by an earlier
        // save rather than blanking it: the weight trigger only WARNs on a null weight and the default threshold
        // filters that out, so the emptied record would survive the save.
        if (weight == null)
        {
            if (existingRecord == null)
                return false;

            Map<String, Object> keyRow = new CaseInsensitiveHashMap<>();
            keyRow.put("lsid", existingRecord.get("lsid"));
            ti.getUpdateService().deleteRows(_user, _container, List.of(keyRow), null, context);

            return true;
        }

        Map<String, Object> saveRow = new CaseInsensitiveHashMap<>();
        saveRow.put("Id", row.get("Id"));
        saveRow.put("date", date);
        saveRow.put("taskid", taskId);
        saveRow.put("qcstate", row.get("qcstate"));
        saveRow.put("performedby", row.get("performedby"));
        saveRow.put("objectid", existingRecord != null ? existingRecord.get("objectid") : new GUID().toString());
        saveRow.put("weight", weight);

        List<Map<String, Object>> rows = new ArrayList<>();
        rows.add(saveRow);

        if (existingRecord != null)
        {
            ti.getUpdateService().updateRows(_user, _container, rows, null, null, context);
        }
        else
        {
            ti.getUpdateService().insertRows(_user, _container, rows, errors, null, context);
        }

        if (errors.hasErrors())
            throw errors;

        return true;
    }

    public void clinicalMoveNotification(final String animalId, final String date)
    {
        //check whether Death Notification is enabled
        if (!NotificationService.get().isActive(new NBRIClinicalMoveNotification(), _container) || !NotificationService.get().isServiceEnabled())
        {
            _log.info("NBRI Clinical Move notification service is not enabled, will not send clinical move notification.");
            return;
        }

        try (DbScope.Transaction transaction = StudyService.get().getDatasetSchema().getScope().ensureTransaction())
        {
            // Add a post commit task to run provider update in another thread once this transaction is complete.
            transaction.addCommitTask(() ->
                    JobRunner.getDefault().execute(() -> {
                        final Container container = _container;
                        final User user = _user;
                        NBRIClinicalMoveNotification notification = new NBRIClinicalMoveNotification();
                        String subject = "Clinical Move Notification: " + animalId;

                        // get recipients
                        Set<UserPrincipal> recipients = NotificationService.get().getRecipients(notification, container);
                        if (recipients.isEmpty())
                        {
                            _log.warn("No NBRI recipients set, skipping clinical move notification");
                            return;
                        }

                        String remark = (String) EHRDemographicsService.get().getAnimal(container, animalId).getActiveHousing().getFirst().get("remark");
                        String performedBy = (String) EHRDemographicsService.get().getAnimal(container, animalId).getActiveHousing().getFirst().get("performedBy");

                        //construct html for email notification
                        final StringBuilder html = new StringBuilder();
                        html.append("Animal ").append(PageFlowUtil.filter(animalId)).append(" has been moved for Veterinary Treatment on ").append(date).append(".<br>");
                        html.append("Performed By: ").append(PageFlowUtil.filter(performedBy)).append("<br>");
                        html.append("Remark: ").append(PageFlowUtil.filter(remark)).append("<br><br>");

                        //append animal details
                        appendAnimalDetails(html, animalId, container);

                        // send Clinical Move Notification
                        _log.debug("NBRI Clinical Move notification job sending email for animal {} in container {}", animalId, container.getPath());
                        TriggerScriptNotification.sendMessage(subject, html.toString(), recipients, container, user);
                    }), DbScope.CommitTaskOption.POSTCOMMIT);

            transaction.commit();
        }
    }

    public void sendDeathNotification(final String animalId)
    {
        //check whether Death Notification is enabled
        if (!NotificationService.get().isActive(new NBRIDeathNotification(), _container) || !NotificationService.get().isServiceEnabled())
        {
            _log.info("NBRI Death notification service is not enabled, will not send death notification.");
            return;
        }

        try (DbScope.Transaction transaction = StudyService.get().getDatasetSchema().getScope().ensureTransaction())
        {
            // Add a post commit task to run provider update in another thread once this transaction is complete.
            transaction.addCommitTask(() ->
                    JobRunner.getDefault().execute(() -> {
                        final Container container = _container;
                        final User user = _user;
                        String subject = "Death Notification: " + animalId;

                        // get recipients
                        Set<UserPrincipal> recipients = NotificationService.get().getRecipients(new NBRIDeathNotification(), container);
                        if (recipients.isEmpty())
                        {
                            _log.warn("No NBRI recipients set, skipping death notification");
                            return;
                        }

                        //get death info
                        TableInfo deaths = getTableInfo("study", "deathNotification");
                        TableSelector deathsTs = new TableSelector(deaths, PageFlowUtil.set("Id", "date", "performedBy"), new SimpleFilter(FieldKey.fromString("Id"), animalId), null);
                        final Mutable<Date> deathDate = new MutableObject<>();
                        final Mutable<String> performedBy = new MutableObject<>();
                        deathsTs.forEach(rs -> {
                            if (rs.getString("date") != null)
                            {
                                Date date = ConvertHelper.convert(rs.getString("date"), Date.class);
                                deathDate.setValue(date);
                                performedBy.setValue(rs.getString("performedBy"));
                            }
                        });

                        //construct html for email notification
                        final StringBuilder html = new StringBuilder();
                        if (deathDate.get() == null)
                        {
                            _log.error("NBRI death notification job found no death date for animal {} in container {}", animalId, _container.getPath());
                            html.append("Death date not found. Please contact system administrator.").append("<br>");
                            return;
                        }
                        html.append("Animal '").append(PageFlowUtil.filter(animalId)).append("' has been declared dead on '").append(_dateFormat.format(deathDate.get())).append("'.<br>");
                        html.append("Performed By: ").append(PageFlowUtil.filter(performedBy.get())).append("<br><br>");

                        //append animal details
                        appendAnimalDetails(html, animalId, container, true);

                        //append link to a new Necropsy Request
                        String url = new ActionURL("ehr", "dataEntryForm", container)
                                .addParameter("formType", NBRINecropsyBaseFormType.REQUEST).getURIString();
                        html.append("<a href='").append(PageFlowUtil.filter(url)).append("'>");

                        html.append("Click here to request a Necropsy</a><br>");

                        // send Death Notification
                        _log.debug("NBRI Death notification job sending email for animal {} in container {}", animalId, container.getPath());
                        TriggerScriptNotification.sendMessage(subject, html.toString(), recipients, container, user);
                    }), DbScope.CommitTaskOption.POSTCOMMIT);

            transaction.commit();
        }
    }

    /** True if a necropsy request for this animal exists on a task other than the given one. */
    public boolean necropsyRequestExists(String id, String taskid)
    {
        return existsOnOtherTask("necropsyRequest", id, taskid);
    }

    /** True if a necropsy for this animal exists on a task other than the given one. */
    public boolean necropsyExists(String id, String taskid)
    {
        return existsOnOtherTask("necropsy", id, taskid);
    }

    private boolean existsOnOtherTask(String queryName, String id, String taskid)
    {
        SimpleFilter filter = new SimpleFilter(FieldKey.fromString("Id"), id);
        if (taskid != null)
            filter.addCondition(FieldKey.fromString("taskid"), taskid, CompareType.NEQ_OR_NULL);

        return new TableSelector(getTableInfo("study", queryName), filter, null).exists();
    }

    public void upsertNecropsyAlias(String id, Object date, String accessionNo, String qcStateLabel, @Nullable String performedby) throws SQLException, BatchValidationException, QueryUpdateServiceException, DuplicateKeyException, InvalidKeyException
    {
        TableInfo ti = getTableInfo("study", "alias");
        SimpleFilter filter = new SimpleFilter(FieldKey.fromString("Id"), id);
        filter.addCondition(FieldKey.fromString("category"), NECROPSY_ALIAS_CATEGORY);
        List<String> existing = new TableSelector(ti, PageFlowUtil.set("objectid"), filter, new Sort("date")).getArrayList(String.class);

        Map<String, Object> row = new CaseInsensitiveHashMap<>();
        row.put("Id", id);
        row.put("alias", accessionNo);
        row.put("category", NECROPSY_ALIAS_CATEGORY);
        row.put("date", ConvertHelper.convert(date, Date.class));
        row.put("QCStateLabel", qcStateLabel);
        row.put("performedby", performedby != null ? performedby : String.valueOf(_user.getUserId()));
        row.put("objectid", existing.isEmpty() ? new GUID().toString() : existing.getFirst());

        QueryUpdateService qus = Objects.requireNonNull(ti.getUpdateService(), "study.alias is not updatable");
        BatchValidationException errors = new BatchValidationException();
        if (existing.isEmpty())
            qus.insertRows(_user, _container, List.of(row), errors, null, getExtraContext());
        else
            qus.updateRows(_user, _container, List.of(row), null, errors, null, getExtraContext());

        if (errors.hasErrors())
            throw errors;
    }

    /** Removes the necropsy rows of a deleted necropsy task, including any a draft later stage left behind. */
    public void deleteNecropsyData(String taskid) throws QueryUpdateServiceException, SQLException, BatchValidationException, InvalidKeyException
    {
        if (taskid == null)
            return;

        for (String queryName : List.of("necropsyRequest", "necropsy", "procedureStaff", "grossPathology", "tissueMeasurements", "tissueDisposition", "preliminaryDiagnoses", "histology", "finalDiagnoses", "necropsyFinal"))
        {
            TableInfo ti = getTableInfo("study", queryName);
            QueryUpdateService qus = ti.getUpdateService();
            if (qus == null)
                continue;

            List<Map<String, Object>> keys = List.of(new TableSelector(ti, PageFlowUtil.set("lsid"), new SimpleFilter(FieldKey.fromString("taskid"), taskid), null).getMapArray());
            if (!keys.isEmpty())
                qus.deleteRows(_user, _container, keys, null, getExtraContext());
        }
    }

    /** Emails the notification for the necropsy status just reached, once the save commits. */
    public void sendNecropsyNotification(final String taskid, final String status)
    {
        // TODO: NBRINecropsyPreliminaryNotification and NBRINecropsyFinalNotification are unregistered until they can carry the printable report (nbri_ehr-necropsyReport.view), e.g. as a PDF rendered by PuppeteerService
        if (taskid == null || !NBRI_EHRManager.NECROPSY_REQUEST_PENDING.equals(status))
            return;

        final String formType = NBRINecropsyBaseFormType.REQUEST;
        final AbstractEHRNotification notification = new NBRINecropsyRequestNotification();

        if (!NotificationService.get().isServiceEnabled() || !NotificationService.get().isActive(notification, _container))
        {
            _log.info("{} is not enabled, will not send it.", notification.getName());
            return;
        }

        try (DbScope.Transaction transaction = StudyService.get().getDatasetSchema().getScope().ensureTransaction())
        {
            transaction.addCommitTask(() ->
                    JobRunner.getDefault().execute(() -> {
                        Set<UserPrincipal> recipients = NotificationService.get().getRecipients(notification, _container);
                        if (recipients.isEmpty())
                        {
                            _log.warn("No recipients set, skipping {}", notification.getName());
                            return;
                        }

                        Map<String, Object> request = getNecropsyRequest(taskid);
                        if (request == null)
                        {
                            _log.warn("{} not sent: no necropsy request for task {}", notification.getName(), taskid);
                            return;
                        }

                        String id = (String) request.get("Id");
                        StringBuilder html = new StringBuilder();
                        html.append("Status: ").append(PageFlowUtil.filter(status)).append("<br>");
                        appendNecropsyRequestDetails(html, request);
                        appendAnimalDetails(html, id, _container, true);
                        appendNecropsyLinks(html, taskid, formType);

                        TriggerScriptNotification.sendMessage(notification.getEmailSubject(_container) + ": " + id, html.toString(), recipients, _container, _user);
                    }), DbScope.CommitTaskOption.POSTCOMMIT);

            transaction.commit();
        }
    }

    /** The task's request details, plus the animal from its necropsy request. */
    private @Nullable Map<String, Object> getNecropsyRequest(String taskid)
    {
        SimpleFilter taskFilter = new SimpleFilter(FieldKey.fromString("taskid"), taskid);
        String[] ids = new TableSelector(getTableInfo("study", "necropsyRequest"), PageFlowUtil.set("Id"), taskFilter, null).getArray(String.class);
        if (ids.length == 0)
            return null;

        TableInfo ti = getTableInfo("nbri_ehr", "necropsyTask");
        List<FieldKey> keys = List.of(
                FieldKey.fromString("Date"),
                FieldKey.fromString("SubmittingPI"),
                FieldKey.fromString("SubmittingVet/DisplayName"),
                FieldKey.fromString("PriorityCode"),
                FieldKey.fromString("Sensitive"),
                FieldKey.fromString("SensitiveReason"));
        final Map<FieldKey, ColumnInfo> cols = QueryService.get().getColumns(ti, keys);

        final Map<String, Object> request = new CaseInsensitiveHashMap<>();
        request.put("Id", ids[0]);
        new TableSelector(ti, cols.values(), taskFilter, null).forEach(object -> {
            Results rs = new ResultsImpl(object, cols);
            for (FieldKey key : keys)
                request.put(key.toString(), rs.getObject(key));
        });

        return request;
    }

    private void appendNecropsyRequestDetails(StringBuilder html, Map<String, Object> request)
    {
        Date date = ConvertHelper.convert(request.get("Date"), Date.class);
        boolean sensitive = Boolean.TRUE.equals(ConvertHelper.convert(request.get("Sensitive"), Boolean.class));

        html.append("Request Date: ").append(date == null ? "" : PageFlowUtil.filter(_dateFormat.format(date))).append("<br>");
        html.append("Submitting PI: ").append(PageFlowUtil.filter(request.get("SubmittingPI"))).append("<br>");
        html.append("Submitting Vet: ").append(PageFlowUtil.filter(request.get("SubmittingVet/DisplayName"))).append("<br>");
        html.append("Priority: ").append(PageFlowUtil.filter(request.get("PriorityCode"))).append("<br>");
        html.append("Sensitive: ").append(sensitive ? "Yes" : "No").append("<br>");
        if (sensitive)
            html.append("Sensitive Reason: ").append(PageFlowUtil.filter(request.get("SensitiveReason"))).append("<br>");
        html.append("<br>");
    }

    private void appendNecropsyLinks(StringBuilder html, String taskid, String formType)
    {
        String reportUrl = new ActionURL("ehr", "dataEntryFormDetails", _container)
                .addParameter("formType", formType).addParameter("taskid", taskid).getURIString();
        html.append("<br><a href='").append(PageFlowUtil.filter(reportUrl)).append("'>Click here to view this necropsy</a><br>");

        String nextStage = switch (formType)
        {
            case NBRINecropsyBaseFormType.REQUEST -> NBRINecropsyBaseFormType.PRELIMINARY;
            case NBRINecropsyBaseFormType.PRELIMINARY -> NBRINecropsyBaseFormType.FINAL;
            default -> null;
        };
        if (nextStage != null)
        {
            String enterUrl = new ActionURL("ehr", "dataEntryForm", _container)
                    .addParameter("formType", nextStage).addParameter("taskid", taskid).getURIString();
            html.append("<a href='").append(PageFlowUtil.filter(enterUrl)).append("'>Click here to enter ")
                    .append(NBRINecropsyBaseFormType.PRELIMINARY.equals(nextStage) ? "preliminary" : "final").append(" necropsy results</a><br>");
        }

        String allUrl = new ActionURL("query", "executeQuery", _container)
                .addParameter("schemaName", "nbri_ehr").addParameter("query.queryName", "necropsyTask").getURIString();
        html.append("<a href='").append(PageFlowUtil.filter(allUrl)).append("'>Click here to view all necropsies</a><br>");
    }

    private void appendAnimalDetails(StringBuilder html, String id, final Container container)
    {
        appendAnimalDetails(html, id, container, false);
    }

    /** With finalRecords set, reports the animal's last housing and assignments instead of its active ones. */
    private void appendAnimalDetails(StringBuilder html, String id, final Container container, boolean finalRecords)
    {
        String tdFieldStyle = "\"border: 1px solid #000000;padding:5px;background-color:lightgray\"";
        String tdValueStyle = "\"border: 1px solid #000000;padding:5px;\"";

        String tableStyle = "\"" +
                "        border-collapse: collapse;" +
                "        border: 1px solid #000000;\"";

        String cage = getCage(id, container, finalRecords);
        if (cage == null)
            cage = "Not Found";

        html.append("<table style=").append(tableStyle).append(">");
        html.append("<tr><td style=").append(tdFieldStyle).append(">").append("Id").append("</td>").append("<td style=").append(tdValueStyle).append(">").append(PageFlowUtil.filter(id)).append("</td></tr>");
        html.append("<tr><td style=").append(tdFieldStyle).append(">").append("Location").append("</td>").append("<td style=").append(tdValueStyle).append(">").append(PageFlowUtil.filter(cage)).append("</td></tr>");
        html.append("<tr><td style=").append(tdFieldStyle).append(">").append("Project").append("</td>").append("<td style=").append(tdValueStyle).append(">").append(PageFlowUtil.filter(getProject(id, finalRecords))).append("</td></tr>");
        html.append("<tr><td style=").append(tdFieldStyle).append(">").append("Protocol").append("</td>").append("<td style=").append(tdValueStyle).append(">").append(PageFlowUtil.filter(getProtocol(id, finalRecords))).append("</td></tr>");
        html.append("</table>");
        html.append("<br>");
        ActionURL url = new ActionURL("ehr", "participantView", container).addParameter("participantId", id);
        html.append(EmailLinks.link("Click here to view this animal's clinical details", url)).append("<br>");
    }

    private SimpleFilter getRecordFilter(String id, boolean finalRecords)
    {
        SimpleFilter filter = new SimpleFilter(FieldKey.fromString("Id"), id);
        if (!finalRecords)
            filter.addCondition(FieldKey.fromString("enddate"), null, CompareType.ISBLANK);
        return filter;
    }

    private @Nullable String getCage(String id, Container container, boolean finalRecords)
    {
        if (!finalRecords)
        {
            List<Map<String, Object>> activeHousing = EHRDemographicsService.get().getAnimal(container, id).getActiveHousing();
            return activeHousing == null || activeHousing.isEmpty() ? null : (String) activeHousing.getFirst().get("cage/cage");
        }

        TableInfo ti = getTableInfo("study", "demographicsLastHousing");
        FieldKey cageKey = FieldKey.fromString("cage/location");
        final Map<FieldKey, ColumnInfo> cols = QueryService.get().getColumns(ti, PageFlowUtil.set(cageKey));
        TableSelector ts = new TableSelector(ti, cols.values(), getRecordFilter(id, true), null);
        final Mutable<String> cage = new MutableObject<>();
        ts.forEach(object -> cage.setValue(new ResultsImpl(object, cols).getString(cageKey)));
        return cage.get();
    }

    private String getProject(String id, boolean finalRecords)
    {
        TableInfo ti = getTableInfo("study", finalRecords ? "demographicsLastProject" : "assignment");
        FieldKey projectKey = FieldKey.fromString("project/name");
        final Map<FieldKey, ColumnInfo> cols = QueryService.get().getColumns(ti, PageFlowUtil.set(projectKey));
        TableSelector ts = new TableSelector(ti, cols.values(), getRecordFilter(id, finalRecords), null);
        final Mutable<String> project = new MutableObject<>();
        ts.forEach(object -> project.setValue(new ResultsImpl(object, cols).getString(projectKey)));
        return project.get();
    }

    private String getProtocol(String id, boolean finalRecords)
    {
        TableInfo ti = getTableInfo("study", finalRecords ? "demographicsLastProtocol" : "protocolAssignment");
        SimpleFilter filter = getRecordFilter(id, finalRecords);

        Set<FieldKey> keys = new HashSet<>();
        keys.add(FieldKey.fromString("protocol/displayName"));
        keys.add(FieldKey.fromString("protocol/InvestigatorId/LastName"));
        final Map<FieldKey, ColumnInfo> cols = QueryService.get().getColumns(ti, keys);
        TableSelector ts = new TableSelector(ti, cols.values(), filter, null);

        final Mutable<String> protocol = new MutableObject<>();

        ts.forEach(object -> {
            Results rs = new ResultsImpl(object, cols);
            String displayName = rs.getString(FieldKey.fromString("protocol/displayName"));
            String inves = rs.getString(FieldKey.fromString("protocol/InvestigatorId/LastName"));
            if (displayName == null)
            {
                protocol.setValue("None");
            }
            else
            {
                protocol.setValue(displayName + (inves == null ? "" : " (" + inves + ")"));
            }
        });
        return protocol.get();
    }

    public String createAssignmentRecord(String dataset, String id, Map<String, Object> row) throws SQLException, BatchValidationException, QueryUpdateServiceException, InvalidKeyException, DuplicateKeyException
    {
        BatchValidationException errors = new BatchValidationException();
        Date date = ConvertHelper.convert(row.get("date"), Date.class);
        if (id == null || date == null)
            return "Attempting to create an assignment record with no id or date";

        TableInfo ti = getTableInfo("study", dataset);

        String taskId = ConvertHelper.convert(row.get("taskid"), String.class);
        if (taskId == null) {
            return "Attempting to create an assignment record with no taskid";
        }

        String qcstate = ConvertHelper.convert(row.get("qcstate"), String.class);
        if (qcstate == null) {
            return "Attempting to create an assignment record with no qcstate";
        }

        String performedby = ConvertHelper.convert(row.get("performedby"), String.class);
        if (performedby == null) {
            return "Attempting to create an assignment record with no performedby";
        }

        boolean updateRecord = false;

        // If there is already an assignment record of this kind for this task, update that record
        SimpleFilter filter = new SimpleFilter(FieldKey.fromString("Id"), id);
        filter.addCondition(FieldKey.fromString("taskid"), taskId);
        TableSelector ts = new TableSelector(ti, PageFlowUtil.set("lsid", "objectid"), filter, null);
        if (ts.exists())
        {
            updateRecord = true;
        }

        Map<String, Object> saveRow = new CaseInsensitiveHashMap<>();
        saveRow.put("Id", id);
        saveRow.put("date", date);
        saveRow.put("taskId", taskId);
        saveRow.put("qcstate", qcstate);
        saveRow.put("performedby", performedby);
        if (updateRecord)
        {
            saveRow.put("objectid", ts.getMap().get("objectid"));
        }
        else
        {
            saveRow.put("objectid", new GUID().toString());
        }

        String project = ConvertHelper.convert(row.get("project"), String.class);
        if (project != null)
        {
            saveRow.put("project", project);
        }
        else if (dataset.equalsIgnoreCase("assignment"))
        {
            return "Attempting to create a project assignment record with no project";
        }

        String protocol = ConvertHelper.convert(row.get("protocol"), String.class);
        if (protocol != null)
        {
            saveRow.put("protocol", protocol);
        }
        else if (dataset.equalsIgnoreCase("protocolAssignment"))
        {
            return "Attempting to create a protocol assignment record with no protocol";
        }

        String groupId = ConvertHelper.convert(row.get("groupId"), String.class);
        if (groupId != null)
        {
            saveRow.put("groupId", groupId);
        }
        else if (dataset.equalsIgnoreCase("animal_group_members"))
        {
            return "Attempting to create a group assignment record with no group";
        }

        List<Map<String, Object>> rows = new ArrayList<>();
        rows.add(saveRow);

        if (updateRecord)
        {
            ti.getUpdateService().updateRows(_user, _container, rows, null, null, getExtraContext());
        }
        else
        {
            ti.getUpdateService().insertRows(_user, _container, rows, errors, null, getExtraContext());
        }

        if (errors.hasErrors())
            throw errors;

        return null;
    }

    public int getUserId (String displayName)
    {
        User u = UserManager.getUserByDisplayName(displayName);
        return null != u ? u.getUserId() : -1;
    }

    public long totalHousingRecords(String location)
    {
        TableInfo ti = getTableInfo("study", "housing");

        SimpleFilter filter = new SimpleFilter(FieldKey.fromString("isActive"), true);
        filter.addCondition(FieldKey.fromString("cage"), location);
        TableSelector ts = new TableSelector(ti, PageFlowUtil.set("Id"), filter, null);

        return ts.getRowCount();
    }

    public long totalRecords(String schemaName, String queryName, String columnName, String value)
    {
        TableInfo ti = getTableInfo(schemaName, queryName);

        SimpleFilter filter = new SimpleFilter(FieldKey.fromString(columnName), value);
        TableSelector ts = new TableSelector(ti, PageFlowUtil.set(columnName), filter, null);

        return ts.getRowCount();
    }

    // Rooms and cages are scoped to the trigger's own container, but housing lives in the EHR study folder, which is
    // often an ancestor. Read from _container instead and the occupancy check finds nothing and passes vacuously.
    private TableInfo getHousingTableInfo()
    {
        Container studyContainer = EHRService.get().getEHRStudyContainer(_container);
        if (studyContainer == null)
            throw new IllegalStateException("No EHR study container is configured for: " + _container.getPath());

        UserSchema us = QueryService.get().getUserSchema(_user, studyContainer, "study");
        if (us == null)
            throw new IllegalArgumentException("Unable to find schema: study");

        TableInfo ti = us.getTable("housing");
        if (ti == null)
            throw new IllegalArgumentException("Unable to find table: study.housing");

        return ti;
    }

    /** Message naming the animals whose housing outlasts a room's proposed disabled date, or null when it is clear. */
    public String animalsRemainingInRoom(String room, Object dateDisabled)
    {
        Date disabled = toDate(dateDisabled);
        if (room == null || disabled == null)
            return null;

        FieldKey enddate = FieldKey.fromString("enddate");
        SimpleFilter filter = new SimpleFilter(FieldKey.fromString("room"), room);
        // A record still in data entry is not yet an occupancy, so it must not block the room.
        filter.addCondition(FieldKey.fromParts("QCState", "PublicData"), true);
        filter.addClause(new SimpleFilter.OrClause(
                CompareType.ISBLANK.createFilterClause(enddate, null),
                CompareType.DATE_GT.createFilterClause(enddate, disabled)));

        Set<String> ids = new TreeSet<>();
        for (String id : new TableSelector(getHousingTableInfo(), PageFlowUtil.set("Id"), filter, null).getArrayList(String.class))
        {
            if (id != null)
                ids.add(id);
        }

        if (ids.isEmpty())
            return null;

        List<String> named = ids.stream().limit(MAX_NAMED_ANIMALS).toList();
        StringBuilder message = new StringBuilder("Cannot disable this room: ")
                .append(ids.size())
                .append(ids.size() == 1 ? " animal is" : " animals are")
                .append(" still housed there: ")
                .append(String.join(", ", named));

        if (ids.size() > named.size())
            message.append(", and ").append(ids.size() - named.size()).append(" more");

        return message.append(".").toString();
    }

    /**
     * Applies a room's disabled date to its cages. A cage carrying a date of its own keeps it; only cages with no date,
     * or with the date this room last cascaded, follow the room.
     */
    public int cascadeCageDateDisabled(String room, Object newValue, Object priorValue) throws QueryUpdateServiceException, SQLException, BatchValidationException, InvalidKeyException
    {
        Date newDate = toDate(newValue);
        Date priorDate = toDate(priorValue);

        if (room == null || sameInstant(newDate, priorDate))
            return 0;

        FieldKey dateDisabled = FieldKey.fromString("dateDisabled");
        SimpleFilter filter = new SimpleFilter(FieldKey.fromString("room"), room);

        if (newDate == null)
        {
            // Clearing a room only undoes the cascade it previously applied.
            if (priorDate == null)
                return 0;

            filter.addCondition(dateDisabled, priorDate, CompareType.DATE_EQUAL);
        }
        else if (priorDate == null)
        {
            filter.addCondition(dateDisabled, null, CompareType.ISBLANK);
        }
        else
        {
            filter.addClause(new SimpleFilter.OrClause(
                    CompareType.ISBLANK.createFilterClause(dateDisabled, null),
                    CompareType.DATE_EQUAL.createFilterClause(dateDisabled, priorDate)));
        }

        TableInfo ti = getTableInfo("ehr_lookups", "cage");
        List<String> locations = new TableSelector(ti, PageFlowUtil.set("location"), filter, null).getArrayList(String.class);
        if (locations.isEmpty())
            return 0;

        List<Map<String, Object>> rows = new ArrayList<>();
        List<Map<String, Object>> keys = new ArrayList<>();
        for (String location : locations)
        {
            Map<String, Object> row = new CaseInsensitiveHashMap<>();
            row.put("location", location);
            row.put("dateDisabled", newDate);
            rows.add(row);

            Map<String, Object> key = new CaseInsensitiveHashMap<>();
            key.put("location", location);
            keys.add(key);
        }

        BatchValidationException errors = new BatchValidationException();
        ti.getUpdateService().updateRows(_user, _container, rows, keys, errors, null, getExtraContext());

        if (errors.hasErrors())
            throw errors;

        return rows.size();
    }

    /** A date of today is not in the future, whatever its time. */
    public boolean isAfterToday(Object value)
    {
        Date date = toDate(value);

        return date != null && DateUtils.truncate(date, Calendar.DATE).after(DateUtils.truncate(new Date(), Calendar.DATE));
    }

    // An absent field reaches a trigger helper as Rhino's Undefined, which ConvertHelper stringifies to "undefined"
    // and then fails to parse. Only null and a real value get past here.
    private Date toDate(Object value)
    {
        if (value == null || "undefined".equals(value.toString()))
            return null;

        return ConvertHelper.convert(value, Date.class);
    }

    // Timestamp.equals(Date) is asymmetric, so the same instant read from a row map and from the database can compare
    // unequal.
    private boolean sameInstant(Date a, Date b)
    {
        if (a == null || b == null)
            return a == b;

        return a.getTime() == b.getTime();
    }

    private record CageInfo(String location, String room, @Nullable Date dateDisabled, @Nullable String cageType) {}

    private record CageHold(int rowId, String primaryCage, String holdCage, Date date, @Nullable Date enddate) {}

    private @Nullable CageInfo getCage(@Nullable String location)
    {
        if (location == null)
            return null;

        SimpleFilter filter = new SimpleFilter(FieldKey.fromString("location"), location);
        Map<String, Object> row = new TableSelector(getTableInfo("ehr_lookups", "cage"), PageFlowUtil.set("location", "room", "dateDisabled", "cage_type"), filter, null).getMap();
        if (row == null)
            return null;

        return new CageInfo(location, (String) row.get("room"), toDate(row.get("dateDisabled")), (String) row.get("cage_type"));
    }

    private List<CageHold> getCageHolds(SimpleFilter filter)
    {
        List<CageHold> holds = new ArrayList<>();
        new TableSelector(getTableInfo(NBRI_EHRSchema.NAME, "cageHolds"), PageFlowUtil.set("rowid", "primaryCage", "holdCage", "date", "enddate"), filter, new Sort("date")).forEachMap(row ->
                holds.add(new CageHold((Integer) row.get("rowid"), (String) row.get("primaryCage"), (String) row.get("holdCage"), toDate(row.get("date")), toDate(row.get("enddate")))));
        return holds;
    }

    private static SimpleFilter cageHoldFilter(Collection<String> locations)
    {
        SimpleFilter filter = new SimpleFilter();
        filter.addClause(new SimpleFilter.OrClause(
                new SimpleFilter.InClause(FieldKey.fromString("primaryCage"), locations),
                new SimpleFilter.InClause(FieldKey.fromString("holdCage"), locations)));
        return filter;
    }

    // Half-open: a hold ending at the moment another starts does not overlap it.
    private static boolean overlapsOpenEnded(Date start, @Nullable Date end, Date otherStart, @Nullable Date otherEnd)
    {
        return (end == null || otherStart.before(end)) && (otherEnd == null || otherEnd.after(start));
    }

    private String formatPeriod(Date start, @Nullable Date end)
    {
        return _dateFormat.format(start) + " to " + (end == null ? "ongoing" : _dateFormat.format(end));
    }

    /** The room both cages are in, or null when either is unknown or they are in different rooms. */
    public @Nullable String cageHoldRoom(String primaryCage, String holdCage)
    {
        CageInfo primary = getCage(primaryCage);
        CageInfo hold = getCage(holdCage);
        return primary != null && hold != null && Objects.equals(primary.room(), hold.room()) ? primary.room() : null;
    }

    /** Field name to message for each rule a cage hold save would break. */
    public Map<String, String> validateCageHold(Object rowIdValue, String primaryCage, String holdCage, Object dateValue, Object enddateValue)
    {
        Map<String, String> errors = new LinkedHashMap<>();
        Integer rowId = ConvertHelper.convert(rowIdValue, Integer.class);
        Date date = toDate(dateValue);
        Date enddate = toDate(enddateValue);
        if (primaryCage == null || holdCage == null || date == null)
            return errors;

        if (enddate != null && enddate.before(date))
            errors.put("enddate", "The hold cannot end before it starts.");

        if (primaryCage.equals(holdCage))
        {
            errors.put("holdCage", "A cage cannot be held with itself.");
            return errors;
        }

        CageInfo primary = getCage(primaryCage);
        CageInfo hold = getCage(holdCage);
        if (primary == null)
            errors.put("primaryCage", "Unknown cage: " + primaryCage + ".");
        if (hold == null)
            errors.put("holdCage", "Unknown cage: " + holdCage + ".");
        if (primary == null || hold == null)
            return errors;

        if (!Objects.equals(primary.room(), hold.room()))
            errors.put("holdCage", "Held cages must be in the same room: " + primaryCage + " is in " + primary.room() + " and " + holdCage + " is in " + hold.room() + ".");

        for (CageInfo cage : List.of(primary, hold))
        {
            if (cage.dateDisabled() != null && (enddate == null || DateUtils.truncate(cage.dateDisabled(), Calendar.DATE).before(DateUtils.truncate(enddate, Calendar.DATE))))
                errors.putIfAbsent(cage == primary ? "primaryCage" : "holdCage", "Cage " + cage.location() + " is disabled as of " + _dateFormat.format(cage.dateDisabled()) + ".");
        }

        getCageHolds(cageHoldFilter(List.of(primaryCage, holdCage))).stream()
                .filter(l -> rowId == null || l.rowId() != rowId)
                .filter(l -> overlapsOpenEnded(date, enddate, l.date(), l.enddate()))
                .findFirst()
                .ifPresent(l -> errors.putIfAbsent("date", "Overlaps the hold on " + l.primaryCage() + " and " + l.holdCage() + ", " + formatPeriod(l.date(), l.enddate()) + ". A cage can be in only one hold at a time."));

        return errors;
    }

    /** A warning for each held cage too small on its own for the animals housed there once the hold ends. */
    public List<String> cageHoldEndWarnings(String primaryCage, String holdCage, Object enddateValue)
    {
        Date enddate = toDate(enddateValue);
        if (enddate == null)
            return List.of();

        return Stream.of(primaryCage, holdCage)
                .filter(Objects::nonNull)
                .map(cage -> cageOvercrowdedOnClose(cage, enddate))
                .filter(Objects::nonNull)
                .toList();
    }

    private @Nullable String cageOvercrowdedOnClose(String location, Date enddate)
    {
        CageInfo cage = getCage(location);
        if (cage == null || cage.cageType() == null)
            return null;

        SimpleFilter typeFilter = new SimpleFilter(FieldKey.fromString("cagetype"), cage.cageType());
        Map<String, Object> type = new TableSelector(getTableInfo("ehr_lookups", "cage_type"), PageFlowUtil.set("sqft", "length", "width", "height"), typeFilter, null).getMap();
        if (type == null)
            return null;

        Double sqFt = ConvertHelper.convert(type.get("sqft"), Double.class);
        Double length = ConvertHelper.convert(type.get("length"), Double.class);
        Double width = ConvertHelper.convert(type.get("width"), Double.class);
        if (sqFt == null && length != null && width != null)
            sqFt = length * width / 144;
        Double height = ConvertHelper.convert(type.get("height"), Double.class);

        // Occupants from the close onward, sized as demographicsCageClass sizes them today.
        FieldKey reqSqFtKey = FieldKey.fromString("Id/CageClass/ReqSqFt");
        FieldKey reqHeightKey = FieldKey.fromString("Id/CageClass/ReqHeight");
        TableInfo housing = getHousingTableInfo();
        Map<FieldKey, ColumnInfo> cols = QueryService.get().getColumns(housing, PageFlowUtil.set(FieldKey.fromString("Id"), reqSqFtKey, reqHeightKey));
        MutableObject<Double> requiredSqFt = new MutableObject<>(0.0);
        MutableObject<Double> requiredHeight = new MutableObject<>(0.0);
        new TableSelector(housing, cols.values(), housedFilter(location, enddate), null).forEach(object -> {
            Results rs = new ResultsImpl(object, cols);
            Double req = ConvertHelper.convert(rs.getObject(reqSqFtKey), Double.class);
            Double reqHeight = ConvertHelper.convert(rs.getObject(reqHeightKey), Double.class);
            if (req != null)
                requiredSqFt.setValue(requiredSqFt.get() + req);
            if (reqHeight != null)
                requiredHeight.setValue(Math.max(requiredHeight.get(), reqHeight));
        });

        List<String> shortfalls = new ArrayList<>();
        if (sqFt != null && requiredSqFt.get() > sqFt)
            shortfalls.add(String.format("needs %.2f sq ft and has %.2f", requiredSqFt.get(), sqFt));
        if (height != null && requiredHeight.get() > height)
            shortfalls.add(String.format("needs %.0f in of height and has %.0f", requiredHeight.get(), height));

        return shortfalls.isEmpty() ? null : "Once the hold ends, " + location + " is too small for the animals housed there: it " + String.join(", and ", shortfalls) + ".";
    }

    // Public housing in the cage still active on or after the date.
    private SimpleFilter housedFilter(String location, Date from)
    {
        FieldKey enddate = FieldKey.fromString("enddate");
        SimpleFilter filter = new SimpleFilter(FieldKey.fromString("cage"), location);
        filter.addCondition(FieldKey.fromParts("QCState", "PublicData"), true);
        filter.addClause(new SimpleFilter.OrClause(
                CompareType.ISBLANK.createFilterClause(enddate, null),
                CompareType.GT.createFilterClause(enddate, from)));
        return filter;
    }

    /** Error for a housing record placing an animal in the hold cage during a hold it wasn't already there for, or null. */
    public @Nullable String housingBlockedByCageHold(@Nullable String id, @Nullable String objectid, String location, Object dateValue, Object enddateValue, @Nullable String oldLocation, Object oldDateValue, Object oldEnddateValue)
    {
        Date date = toDate(dateValue);
        if (location == null || date == null)
            return null;

        Date enddate = toDate(enddateValue);
        Date oldDate = location.equals(oldLocation) ? toDate(oldDateValue) : null;
        Date oldEnddate = toDate(oldEnddateValue);
        SimpleFilter filter = new SimpleFilter(FieldKey.fromString("holdCage"), location);
        return getCageHolds(filter).stream()
                .filter(l -> overlapsOpenEnded(date, enddate, l.date(), l.enddate()))
                .filter(l -> oldDate == null || !overlapsOpenEnded(oldDate, oldEnddate, l.date(), l.enddate()))
                .filter(l -> !housedThroughHoldStart(id, objectid, location, l.date(), date))
                .findFirst()
                .map(l -> location + " is on hold with " + l.primaryCage() + " (" + formatPeriod(l.date(), l.enddate()) + ") and is not available for new housing. House the animal in " + l.primaryCage() + ".")
                .orElse(null);
    }

    // Whether the animal's other public housing keeps it in the cage without a break from the hold start until the date.
    private boolean housedThroughHoldStart(@Nullable String id, @Nullable String objectid, String location, Date holdStart, Date until)
    {
        if (id == null || !until.after(holdStart))
            return false;

        FieldKey enddateKey = FieldKey.fromString("enddate");
        SimpleFilter filter = new SimpleFilter(FieldKey.fromString("Id"), id);
        filter.addCondition(FieldKey.fromParts("QCState", "PublicData"), true);
        filter.addCondition(FieldKey.fromString("date"), until, CompareType.LT);
        filter.addClause(new SimpleFilter.OrClause(
                CompareType.ISBLANK.createFilterClause(enddateKey, null),
                CompareType.GT.createFilterClause(enddateKey, holdStart)));
        if (objectid != null)
            filter.addCondition(FieldKey.fromString("objectid"), objectid, CompareType.NEQ);

        Date coveredUntil = holdStart;
        for (Map<String, Object> stay : new TableSelector(getHousingTableInfo(), PageFlowUtil.set("cage", "date", "enddate"), filter, new Sort("date")).getMapCollection())
        {
            Date stayStart = toDate(stay.get("date"));
            Date stayEnd = toDate(stay.get("enddate"));
            if (!location.equals(stay.get("cage")) || stayStart == null || stayStart.after(coveredUntil))
                return false;
            if (stayEnd == null)
                return true;
            if (stayEnd.after(coveredUntil))
                coveredUntil = stayEnd;
        }

        return !coveredUntil.before(until);
    }

    private boolean isHousedIn(@Nullable String id, String location, Date date)
    {
        if (id == null)
            return false;

        SimpleFilter filter = housedFilter(location, date);
        filter.addCondition(FieldKey.fromString("Id"), id);
        filter.addCondition(FieldKey.fromString("date"), date, CompareType.LTE);
        return new TableSelector(getHousingTableInfo(), filter, null).exists();
    }

    // A hold ending any time on the given day no longer holds its cages that day.
    private Optional<CageHold> cageHoldActiveAfter(Collection<String> locations, Date date)
    {
        Date day = DateUtils.truncate(date, Calendar.DATE);
        return getCageHolds(cageHoldFilter(locations)).stream()
                .filter(l -> l.enddate() == null || DateUtils.truncate(l.enddate(), Calendar.DATE).after(day))
                .findFirst();
    }

    private String cageHoldBlocks(String action, CageHold hold)
    {
        return "Cannot " + action + ": " + hold.primaryCage() + " and " + hold.holdCage() + " are in a cage hold (" + formatPeriod(hold.date(), hold.enddate()) + "). End the hold first.";
    }

    /** Error when the cage is in a current or future hold, or null. */
    public @Nullable String cageHoldsActiveOnDelete(@Nullable String location)
    {
        if (location == null)
            return null;

        return cageHoldActiveAfter(List.of(location), new Date())
                .map(l -> cageHoldBlocks("delete", l))
                .orElse(null);
    }

    /** Error when cages being disabled on the given date are still part of an active hold, or null. */
    public @Nullable String cageHoldsActiveOnDisable(@Nullable String room, @Nullable String location, Object dateDisabledValue)
    {
        Date disabled = toDate(dateDisabledValue);
        if (disabled == null || (room == null && location == null))
            return null;

        Collection<String> locations;
        if (location != null)
        {
            locations = List.of(location);
        }
        else
        {
            SimpleFilter roomFilter = new SimpleFilter(FieldKey.fromString("room"), room);
            locations = new TableSelector(getTableInfo("ehr_lookups", "cage"), PageFlowUtil.set("location"), roomFilter, null).getArrayList(String.class);
            if (locations.isEmpty())
                return null;
        }

        return cageHoldActiveAfter(locations, disabled)
                .map(l -> cageHoldBlocks("disable", l))
                .orElse(null);
    }

    // A birth or pregnancy outcome row announces its own animal, which is the offspring rather than the dam, so the
    // dam has to be read back off the conception the row claims
    public String getConceptionDam(String conceptId)
    {
        if (conceptId == null)
            return null;

        TableInfo ti = getTableInfo("study", "conception");
        SimpleFilter filter = new SimpleFilter(FieldKey.fromString("conceptId"), conceptId);

        return new TableSelector(ti, Collections.singleton("Id"), filter, null).getObject(String.class);
    }

    public boolean canCloseCase()
    {
        return _container.hasPermission(_user, EHRVeterinarianPermission.class);
    }

    public boolean claimsCase(String rowTaskId, @Nullable String caseTaskId, String caseQcLabel, boolean moveRequested)
    {
        return NBRI_EHRSharedDatasetTrigger.claimsCase(_container, _user, rowTaskId, caseTaskId, caseQcLabel, moveRequested);
    }

    /** Returns an error when the protocol does not exist or has expired by the assignment date, or null when it is usable. */
    public String verifyProtocolActive(final String protocol, final Date date)
    {
        Date day = toDay(date);
        if (protocol == null || day == null)
            return null;

        TableSelector ts = new TableSelector(getTableInfo("ehr", "protocol"), PageFlowUtil.set("enddate"), new SimpleFilter(FieldKey.fromString("protocol"), protocol), null);
        if (!ts.exists())
            return "Unknown protocol: " + protocol;

        Date enddate = toDay(ts.getObject(Date.class));
        if (enddate != null && enddate.before(day))
            return "Protocol " + protocol + " expired on " + _dateFormat.format(enddate);

        return null;
    }

    /**
     * Reports an assignment whose species the amendment in effect on its date does not list, or that would exceed the
     * animals approved for its species under any amendment in effect on or after that date. The shared EHR check reaches the protocol through a
     * project, which cannot see a protocol assignment here, so this keys on the protocol directly. Returns the
     * messages joined with "&lt;&gt;", or null when nothing is wrong. The species is passed in, and may be carried
     * by an in-transaction row, because an animal's demographics record may not be written yet.
     */
    public String verifyProtocolCountsForProtocol(final String id, final String protocol, final Date date, @NotNull final String species, @Nullable final String objectid, final List<Map<String, Object>> recordsInTransaction)
    {
        Date day = toDay(date);
        if (id == null || protocol == null || day == null)
            return null;

        // An animal counts against every amendment window that ends on or after its earliest assignment. A window
        // only fails when this row adds the animal to it: priorAssigned holds the animal's other rows of the save
        // plus every saved row, its own saved copy included, so a redate within a window adds nothing.
        final Map<String, Date> otherRows = new CaseInsensitiveHashMap<>();
        final Map<String, Date> priorAssigned = new CaseInsensitiveHashMap<>();
        final Set<String> objectidsBeingSaved = new HashSet<>();
        if (objectid != null)
            objectidsBeingSaved.add(objectid);

        if (recordsInTransaction != null)
        {
            boolean selfSkipped = false;
            for (Map<String, Object> r : recordsInTransaction)
            {
                // a row moved off this protocol in the same save must not leave its saved copy counted here
                String rowObjectid = (String) r.get("objectid");
                if (rowObjectid != null)
                    objectidsBeingSaved.add(rowObjectid);

                String rowId = (String) r.get("Id");
                String rowProtocol = (String) r.get("protocol");
                Date rowDay = toDay(r.get("date"));
                if (rowId == null || rowDay == null || !protocol.equals(rowProtocol))
                    continue;

                // the list carries the row being checked, possibly without its objectid
                if (!selfSkipped && rowId.equalsIgnoreCase(id) && rowDay.equals(day) && (rowObjectid == null || rowObjectid.equals(objectid)))
                {
                    selfSkipped = true;
                    continue;
                }

                String rowSpecies = r.get("species") != null ? (String) r.get("species") : getAnimalSpecies(rowId);
                if (!species.equals(rowSpecies))
                    continue;

                otherRows.merge(rowId, rowDay, (a, b) -> a.before(b) ? a : b);
                if (rowId.equalsIgnoreCase(id))
                    priorAssigned.merge(rowId, rowDay, (a, b) -> a.before(b) ? a : b);
            }
        }

        SimpleFilter savedFilter = new SimpleFilter(FieldKey.fromString("protocol"), protocol);
        savedFilter.addCondition(FieldKey.fromString("Id/dataset/demographics/species"), species);
        savedFilter.addCondition(FieldKey.fromString("qcstate/publicdata"), true);
        new TableSelector(getTableInfo("study", "protocolAssignment"), PageFlowUtil.set("Id", "date", "objectid"), savedFilter, null).forEachMap(row -> {
            String rowId = (String) row.get("Id");
            Date rowDay = toDay(row.get("date"));
            if (rowId == null || rowDay == null)
                return;

            if (rowId.equalsIgnoreCase(id))
                priorAssigned.merge(rowId, rowDay, (a, b) -> a.before(b) ? a : b);
            if (!objectidsBeingSaved.contains((String) row.get("objectid")))
                otherRows.merge(rowId, rowDay, (a, b) -> a.before(b) ? a : b);
        });

        final Date priorFirst = priorAssigned.get(id);
        final Map<String, Date> firstAssigned = new CaseInsensitiveHashMap<>(otherRows);
        firstAssigned.merge(id, day, (a, b) -> a.before(b) ? a : b);

        // protocolCountsEffective keeps only today's amendment, so past windows have to come from the table itself
        SimpleFilter countFilter = new SimpleFilter(FieldKey.fromString("protocol"), protocol);
        countFilter.addCondition(FieldKey.fromString("species"), species);
        countFilter.addCondition(FieldKey.fromString("amendmentId/objectid"), null, CompareType.NONBLANK);
        // an open-ended amendment has no enddate to compare
        countFilter.addClause(new SimpleFilter.OrClause(
                new CompareType.CompareClause(FieldKey.fromString("amendmentId/enddate"), CompareType.DATE_GTE, day),
                new CompareType.CompareClause(FieldKey.fromString("amendmentId/enddate"), CompareType.ISBLANK, null)));

        TableInfo counts = getTableInfo("ehr", "protocol_counts");
        Set<FieldKey> keys = PageFlowUtil.set(FieldKey.fromString("allowed"), FieldKey.fromString("amendmentId/amendmentNumber"), FieldKey.fromString("amendmentId/date"), FieldKey.fromString("amendmentId/enddate"));
        final Map<FieldKey, ColumnInfo> cols = QueryService.get().getColumns(counts, keys);

        final List<String> overLimit = new ArrayList<>();
        final MutableBoolean approved = new MutableBoolean(false);
        new TableSelector(counts, cols.values(), countFilter, new Sort("amendmentId/amendmentNumber")).forEach(object -> {
            Results rs = new ResultsImpl(object, cols);
            Object allowedValue = rs.getObject(FieldKey.fromString("allowed"));
            // federal approval: no count entered approves no animals
            int allowed = allowedValue == null ? 0 : ConvertHelper.convert(allowedValue, Integer.class);

            Date windowStart = toDay(rs.getObject(FieldKey.fromString("amendmentId/date")));
            if (allowedValue != null && windowStart != null && !windowStart.after(day))
                approved.setTrue();

            Date windowEnd = toDay(rs.getObject(FieldKey.fromString("amendmentId/enddate")));
            // an animal already counted in this window adds nothing, even when the window is over its limit
            boolean alreadyCounted = priorFirst != null && (windowEnd == null || !priorFirst.after(windowEnd));
            long used = firstAssigned.values().stream().filter(d -> windowEnd == null || !d.after(windowEnd)).count();
            if (used > allowed && !alreadyCounted)
            {
                overLimit.add(used + " of " + allowed + " allowed under amendment " + rs.getObject(FieldKey.fromString("amendmentId/amendmentNumber")) + ".");
            }
        });

        if (overLimit.isEmpty() && approved.isTrue())
            return null;

        String speciesName = getSpeciesCommonName(species);
        List<String> errors = new ArrayList<>();
        // only the species listed on the amendment in effect on the assignment date may be assigned
        if (approved.isFalse())
            errors.add("Protocol " + protocol + " is not approved for " + speciesName + " on " + _dateFormat.format(day) + ".");
        overLimit.forEach(msg -> errors.add("Protocol " + protocol + ", " + speciesName + ": " + msg));

        return StringUtils.join(errors, "<>");
    }

    /** Falls back to the code for a species with no common name entered. */
    public String getSpeciesCommonName(String code)
    {
        String name = new TableSelector(getTableInfo("ehr_lookups", "species_codes"), PageFlowUtil.set("common_name"), new SimpleFilter(FieldKey.fromString("code"), code), null).getObject(String.class);
        return StringUtils.isBlank(name) ? code : name;
    }

    public @Nullable String getAnimalSpecies(String id)
    {
        AnimalRecord ar = EHRDemographicsService.get().getAnimal(_container, id);
        return ar == null ? null : ar.getSpecies();
    }

    private record Amendment(int rowId, Integer number, Date date, Date enddate) {}

    private List<Amendment> getAmendments(String protocol)
    {
        TableInfo ti = getTableInfo("nbri_ehr", "protocolAmendment");
        SimpleFilter filter = new SimpleFilter(FieldKey.fromString("protocol"), protocol);

        List<Amendment> amendments = new ArrayList<>();
        new TableSelector(ti, PageFlowUtil.set("rowid", "amendmentNumber", "date", "enddate"), filter, new Sort("amendmentNumber")).forEachMap(row ->
                amendments.add(new Amendment((Integer) row.get("rowid"), (Integer) row.get("amendmentNumber"), toDay(row.get("date")), toDay(row.get("enddate")))));

        return amendments;
    }

    /** The highest-numbered amendment below amendmentNumber, or the latest one when amendmentNumber is null. */
    private @Nullable Amendment getPredecessor(List<Amendment> amendments, @Nullable Integer amendmentNumber)
    {
        return amendments.stream()
                .filter(a -> a.number() != null && (amendmentNumber == null || a.number() < amendmentNumber))
                .max(Comparator.comparingInt(Amendment::number))
                .orElse(null);
    }

    private @Nullable Date toDay(Object value)
    {
        Date date = ConvertHelper.convert(value, Date.class);
        return date == null ? null : DateUtils.truncate(date, Calendar.DATE);
    }

    // a null bound leaves that side of the window open
    private boolean overlaps(@Nullable Date start1, @Nullable Date end1, @Nullable Date start2, @Nullable Date end2)
    {
        return (end1 == null || start2 == null || !end1.before(start2)) && (end2 == null || start1 == null || !end2.before(start1));
    }

    public int getNextAmendmentNumber(String protocol)
    {
        Amendment latest = getPredecessor(getAmendments(protocol), null);
        return latest == null ? 0 : latest.number() + 1;
    }

    public @Nullable Date getProtocolEnddate(String protocol)
    {
        TableInfo ti = getTableInfo("ehr", "protocol");
        SimpleFilter filter = new SimpleFilter(FieldKey.fromString("protocol"), protocol);

        return new TableSelector(ti, Collections.singleton("enddate"), filter, null).getArrayList(Date.class).stream().filter(Objects::nonNull).findFirst().orElse(null);
    }

    public boolean hasAmendments(String protocol)
    {
        return !getAmendments(protocol).isEmpty();
    }

    /** True when another saved count row on this amendment already has this species. */
    public boolean hasProtocolCount(String amendmentId, String species, Object rowIdValue)
    {
        Integer rowId = ConvertHelper.convert(rowIdValue, Integer.class);
        SimpleFilter filter = new SimpleFilter(FieldKey.fromString("amendmentId"), amendmentId);
        filter.addCondition(FieldKey.fromString("species"), species);
        if (rowId != null)
            filter.addCondition(FieldKey.fromString("rowid"), rowId, CompareType.NEQ);

        return new TableSelector(getTableInfo("ehr", "protocol_counts"), filter, null).exists();
    }

    public boolean isBeforeDay(Object value, Object other)
    {
        Date date = toDay(value);
        Date otherDate = toDay(other);
        return date != null && otherDate != null && date.before(otherDate);
    }

    public boolean isSameDay(Object value, Object other)
    {
        return Objects.equals(toDay(value), toDay(other));
    }

    /** Field name to message for each rule an amendment save would break. */
    // Rhino hands over numbers from a row as strings or doubles, which never match an Integer parameter, so these take Object
    public Map<String, String> validateAmendment(String protocol, Object rowIdValue, Object amendmentNumberValue, Object dateValue, Object enddateValue, boolean movesPredecessor)
    {
        Map<String, String> errors = new LinkedHashMap<>();
        Integer rowId = ConvertHelper.convert(rowIdValue, Integer.class);
        Integer amendmentNumber = ConvertHelper.convert(amendmentNumberValue, Integer.class);
        Date date = toDay(dateValue);
        Date enddate = toDay(enddateValue);
        if (protocol == null || date == null)
            return errors;

        if (enddate != null && enddate.before(date))
            errors.put("enddate", "End date cannot be before the effective date.");

        Date protocolEnd = getProtocolEnddate(protocol);
        if (protocolEnd != null && date.after(protocolEnd))
            errors.put("date", "Effective date is after the protocol's end date of " + _dateFormat.format(protocolEnd) + ".");

        List<Amendment> others = getAmendments(protocol).stream().filter(a -> rowId == null || a.rowId() != rowId).toList();

        // closePriorAmendment ends the predecessor the day before this amendment takes effect, so it cannot overlap
        Amendment predecessor = movesPredecessor ? getPredecessor(others, amendmentNumber) : null;
        if (predecessor != null && predecessor.date() != null && !date.after(predecessor.date()))
            errors.putIfAbsent("date", "Effective date must be after amendment " + predecessor.number() + "'s effective date of " + _dateFormat.format(predecessor.date()) + ".");

        others.stream()
                .filter(a -> a != predecessor && overlaps(a.date(), a.enddate(), date, enddate))
                .findFirst()
                .ifPresent(a -> errors.putIfAbsent("date", "Overlaps amendment " + a.number() + ", in effect " + (a.date() == null ? "" : _dateFormat.format(a.date())) + " to " + (a.enddate() == null ? "open" : _dateFormat.format(a.enddate())) + "."));

        return errors;
    }

    /** oldDateValue is the amendment's effective date before an update, or null on insert. */
    public void closePriorAmendment(String protocol, Object amendmentNumberValue, Object dateValue, Object oldDateValue) throws Exception
    {
        Integer amendmentNumber = ConvertHelper.convert(amendmentNumberValue, Integer.class);
        Date date = toDay(dateValue);
        Date oldDate = toDay(oldDateValue);
        if (protocol == null || amendmentNumber == null || date == null)
            return;

        Amendment predecessor = getPredecessor(getAmendments(protocol), amendmentNumber);
        if (predecessor == null)
            return;

        // a predecessor that ended the day before the old date follows the move; one already ended earlier is left alone
        boolean wasAdjacent = oldDate != null && Objects.equals(predecessor.enddate(), DateUtils.addDays(oldDate, -1));
        if (!wasAdjacent && predecessor.enddate() != null && predecessor.enddate().before(date))
            return;

        updateAmendmentEnddate(predecessor.rowId(), DateUtils.addDays(date, -1));
    }

    /** Null when the protocol's latest amendment can still run to this end date. */
    public @Nullable String validateProtocolEnddate(String protocol, Object enddateValue)
    {
        Date enddate = toDay(enddateValue);
        if (protocol == null || enddate == null)
            return null;

        Amendment latest = getPredecessor(getAmendments(protocol), null);
        if (latest == null || latest.date() == null || !enddate.before(latest.date()))
            return null;

        return "End date is before amendment " + latest.number() + "'s effective date of " + _dateFormat.format(latest.date()) + ".";
    }

    public void syncLatestAmendmentEnddate(String protocol, Object enddateValue) throws Exception
    {
        Date enddate = toDay(enddateValue);
        Amendment latest = protocol == null ? null : getPredecessor(getAmendments(protocol), null);
        if (latest == null || Objects.equals(latest.enddate(), enddate))
            return;

        updateAmendmentEnddate(latest.rowId(), enddate);
    }

    /** Null when this is the protocol's latest amendment; removing an earlier one would leave a gap between windows. */
    public @Nullable String validateAmendmentDelete(String protocol, Object amendmentNumberValue)
    {
        Integer amendmentNumber = ConvertHelper.convert(amendmentNumberValue, Integer.class);
        if (protocol == null || amendmentNumber == null)
            return null;

        Amendment latest = getPredecessor(getAmendments(protocol), null);
        if (latest == null || latest.number() <= amendmentNumber)
            return null;

        return "Only the latest amendment, " + latest.number() + ", can be deleted.";
    }

    /** Deletes the amendment's counts and runs the amendment now latest to the protocol's end date again. */
    public void afterAmendmentDelete(String protocol, String objectid) throws Exception
    {
        if (objectid != null)
        {
            TableInfo ti = getTableInfo("ehr", "protocol_counts");
            QueryUpdateService qus = ti.getUpdateService();
            if (qus == null)
                throw new IllegalStateException("ehr.protocol_counts is not updatable");

            List<Map<String, Object>> keys = List.of(new TableSelector(ti, PageFlowUtil.set("rowid"), new SimpleFilter(FieldKey.fromString("amendmentId"), objectid), null).getMapArray());
            if (!keys.isEmpty())
                qus.deleteRows(_user, _container, keys, null, getExtraContext());
        }

        if (protocol != null)
            syncLatestAmendmentEnddate(protocol, getProtocolEnddate(protocol));
    }

    private void updateAmendmentEnddate(int rowId, @Nullable Date enddate) throws Exception
    {
        TableInfo ti = getTableInfo("nbri_ehr", "protocolAmendment");
        QueryUpdateService qus = ti.getUpdateService();
        if (qus == null)
            throw new IllegalStateException("nbri_ehr.ProtocolAmendment is not updatable");

        Map<String, Object> row = new CaseInsensitiveHashMap<>();
        row.put("rowid", rowId);
        row.put("enddate", enddate);

        Map<String, Object> key = new CaseInsensitiveHashMap<>();
        key.put("rowid", rowId);

        BatchValidationException errors = new BatchValidationException();
        qus.updateRows(_user, _container, List.of(row), List.of(key), errors, null, getExtraContext());
        if (errors.hasErrors())
            throw errors;
    }

    public boolean isCaseClosed(String caseid)
    {
        SimpleFilter filter = new SimpleFilter(FieldKey.fromString("objectid"), caseid);
        filter.addCondition(FieldKey.fromString("enddate"), null, CompareType.NONBLANK);
        return new TableSelector(getTableInfo("study", "cases"), filter, null).exists();
    }

    public void closeDailyClinicalObs(String caseid, Date enddate)
    {
        TableInfo ti = getTableInfo("study", "observation_order");
        SimpleFilter filter = new SimpleFilter(FieldKey.fromString("caseid"), caseid);
        Collection<Map<String, Object>> orders = new TableSelector(ti, PageFlowUtil.set("objectid", "date", "enddate", "category", "frequency"), filter, null).getMapCollection();

        // A close entered without a time ends the whole day, so an order starting that day has already started
        Date dayStart = DateUtils.truncate(enddate, Calendar.DATE);
        Date startedBy = enddate.equals(dayStart) ? DateUtils.addMilliseconds(DateUtils.addDays(dayStart, 1), -1) : enddate;
        Set<String> notStarted = new CaseInsensitiveHashSet();
        List<Map<String, Object>> toEnd = new ArrayList<>();
        for (Map<String, Object> order : orders)
        {
            String objectId = (String) order.get("objectid");
            Date start = ConvertHelper.convert(order.get("date"), Date.class);
            Date end = ConvertHelper.convert(order.get("enddate"), Date.class);

            // An end date before the start trips the shared EHR end-date WARN and blocks every later save of the case's task; the start date schedules one day but avoids it
            Date newEnd = enddate;
            if (start != null && start.after(enddate))
            {
                if (start.after(startedBy) && isDailyClinicalObs(order))
                    notStarted.add(objectId);
                newEnd = start;
            }
            if (end == null || end.after(newEnd))
                toEnd.add(orderRow(objectId, newEnd));
        }

        if (!toEnd.isEmpty())
        {
            try
            {
                BatchValidationException errors = new BatchValidationException();
                List<Map<String, Object>> keys = toEnd.stream().map(row -> orderRow((String) row.get("objectid"), null)).collect(Collectors.toList());
                List<String> orderIds = keys.stream().map(key -> (String) key.get("objectid")).toList();
                Objects.requireNonNull(ti.getUpdateService()).updateRows(getOrderUser(), _container, toEnd, keys, errors, null, getExtraContext());
                if (errors.hasErrors())
                    throw errors;
                trackCaseSetOrderEnds(ti, orderIds);
            }
            catch (Exception e)
            {
                _log.error("Error closing daily clinical observation orders", e);
            }
        }

        if (notStarted.isEmpty())
            return;

        // The case's own form saves its copies of these orders later in the same transaction, so delete them after commit
        try (DbScope.Transaction transaction = ti.getSchema().getScope().ensureTransaction())
        {
            transaction.addCommitTask(() -> deleteUnobservedOrders(notStarted), DbScope.CommitTaskOption.POSTCOMMIT);
            transaction.commit();
        }
    }

    // Only the orders ensureDailyClinicalObservationOrders creates may be deleted; any other order ends on its start date
    private static boolean isDailyClinicalObs(Map<String, Object> order)
    {
        return "SID".equals(order.get("frequency")) && order.get("category") instanceof String category && NBRI_EHRManager.DAILY_CLINICAL_OBS.contains(category);
    }

    // Undoes a close at oldClose, which ended each order at oldClose or, for one starting after it, at its own start
    public void reopenDailyClinicalObs(String caseid, Date oldClose)
    {
        TableInfo ti = getTableInfo("study", "observation_order");
        SimpleFilter filter = new SimpleFilter(FieldKey.fromString("caseid"), caseid);
        filter.addCondition(FieldKey.fromString("enddate"), null, CompareType.NONBLANK);
        List<String> orderIds = new TableSelector(ti, PageFlowUtil.set("objectid", "date", "enddate"), filter, null).getMapCollection().stream()
                .filter(order -> {
                    Date start = ConvertHelper.convert(order.get("date"), Date.class);
                    Date end = ConvertHelper.convert(order.get("enddate"), Date.class);
                    return end != null && (end.getTime() == oldClose.getTime() || (start != null && start.after(oldClose) && end.getTime() == start.getTime()));
                })
                .map(order -> (String) order.get("objectid"))
                .toList();
        if (orderIds.isEmpty())
            return;

        try
        {
            List<Map<String, Object>> rows = orderIds.stream().map(id -> {
                Map<String, Object> row = orderRow(id, null);
                row.put("enddate", null);
                return row;
            }).toList();
            List<Map<String, Object>> keys = orderIds.stream().map(id -> orderRow(id, null)).toList();
            BatchValidationException errors = new BatchValidationException();
            Objects.requireNonNull(ti.getUpdateService()).updateRows(getOrderUser(), _container, rows, keys, errors, null, getExtraContext());
            if (errors.hasErrors())
                throw errors;
            trackCaseSetOrderEnds(ti, orderIds);
        }
        catch (Exception e)
        {
            _log.error("Error reopening observation orders when their case's close moved later", e);
        }
    }

    private void trackCaseSetOrderEnds(TableInfo ti, Collection<String> orderIds)
    {
        DbScope.Transaction transaction = ti.getSchema().getScope().getCurrentTransaction();
        if (transaction != null)
            CASE_SET_ORDER_ENDS.computeIfAbsent(transaction, _ -> new CaseInsensitiveHashSet()).addAll(orderIds);
    }

    public boolean isOrderEndSetByCase(String orderId)
    {
        DbScope.Transaction transaction = getTableInfo("study", "observation_order").getSchema().getScope().getCurrentTransaction();
        Set<String> orderIds = transaction == null ? null : CASE_SET_ORDER_ENDS.get(transaction);
        return orderIds != null && orderIds.contains(orderId);
    }

    // The saving user may lack insert, update and delete permission on Completed and Review Required orders
    private User getOrderUser()
    {
        return Objects.requireNonNullElse(EHRService.get().getEHRUser(_container, false), _user);
    }

    // Already ended on their start date, so a failure here leaves them closed
    private void deleteUnobservedOrders(Set<String> orderIds)
    {
        try
        {
            SimpleFilter observedFilter = new SimpleFilter(FieldKey.fromString("orderId"), orderIds, CompareType.IN);
            Set<String> observed = new CaseInsensitiveHashSet(new TableSelector(getTableInfo("study", "clinical_observations"), Collections.singleton("orderId"), observedFilter, null).getArrayList(String.class));
            List<Map<String, Object>> keys = orderIds.stream().filter(id -> !observed.contains(id)).map(id -> orderRow(id, null)).collect(Collectors.toList());
            if (!keys.isEmpty())
                Objects.requireNonNull(getTableInfo("study", "observation_order").getUpdateService()).deleteRows(getOrderUser(), _container, keys, null, getExtraContext());
        }
        catch (Exception e)
        {
            _log.error("Error deleting observation orders that had not started when their case closed", e);
        }
    }

    private static Map<String, Object> orderRow(String objectId, @Nullable Date enddate)
    {
        Map<String, Object> row = new CaseInsensitiveHashMap<>();
        row.put("objectid", objectId);
        if (enddate != null)
            row.put("enddate", enddate);
        return row;
    }

    public void ensureDailyClinicalObservationOrders(String id, String caseid, final Date date, String performedby, String qcstate, String taskid, List<Map<String, Object>> ordersInTransaction)
    {
        TableInfo ti = getTableInfo("study", "observation_order");
        SimpleFilter filter = new SimpleFilter(FieldKey.fromString("category"), NBRI_EHRManager.DAILY_CLINICAL_OBS, CompareType.IN);
        filter.addCondition(FieldKey.fromString("caseid"), caseid);
        filter.addCondition(FieldKey.fromParts("frequency"), "SID");
        TableSelector ts = new TableSelector(ti, PageFlowUtil.set("category","frequency"), filter, null);

        List<String> missing = new ArrayList<>(NBRI_EHRManager.DAILY_CLINICAL_OBS);
        ts.forEach(row -> {
            if (row.getString("category") != null)
                missing.remove(row.getString("category"));
        });

        ordersInTransaction.forEach(row -> {
            if (row.get("category") != null && row.get("frequency") != null && row.get("frequency").equals("SID"))
                missing.remove((String)row.get("category"));
        });

        if (!missing.isEmpty())
        {
            try
            {
                List<Map<String, Object>> rows = new ArrayList<>();

                // Get tomorrow's date at 8:00 AM
                LocalDateTime localDateTime = date.toInstant()
                        .atZone(ZoneId.systemDefault())
                        .toLocalDateTime();
                LocalDateTime nextDayAtEight = localDateTime.plusDays(1)
                        .withHour(8)
                        .withMinute(0)
                        .withSecond(0)
                        .withNano(0);

                Date obsDate = Date.from(nextDayAtEight.atZone(ZoneId.systemDefault()).toInstant());

                for (String category : missing)
                {
                    Map<String, Object> row = new CaseInsensitiveHashMap<>();
                    row.put("category", category);
                    row.put("frequency", "SID");
                    row.put("caseid", caseid);
                    row.put("date", obsDate);
                    row.put("Id", id);
                    row.put("qcstate", qcstate);
                    row.put("area", "N/A");
                    row.put("performedby", performedby);
                    row.put("taskid", taskid);
                    row.put("type", "Clinical"); // TODO: Will need to update for behavior
                    rows.add(row);
                }

                BatchValidationException errors = new BatchValidationException();
                Objects.requireNonNull(ti.getUpdateService()).insertRows(getOrderUser(), _container, rows, errors, null, getExtraContext());
                if (errors.hasErrors())
                    throw errors;
            }
            catch (Exception e)
            {
                _log.error("Error adding daily clinical observation orders", e);
            }
        }
    }

    /**
     * Returns the category of an observation type from ehr.observation_types, or null when the type has no
     * category or is not found. Cached for the life of the save batch.
     */
    public String getObservationTypeCategory(String observationType)
    {
        if (observationType == null)
            return null;

        if (!_cachedObservationTypeCategories.containsKey(observationType))
        {
            TableInfo ti = getTableInfo("ehr", "observation_types");
            SimpleFilter filter = new SimpleFilter(FieldKey.fromString("value"), observationType);
            List<String> categories = new TableSelector(ti, Collections.singleton("category"), filter, null).getArrayList(String.class);
            _cachedObservationTypeCategories.put(observationType, categories.isEmpty() ? null : categories.get(0));
        }

        return _cachedObservationTypeCategories.get(observationType);
    }

    // This helper function propagates clinical observations through clinical cases
    public Map<String, Object> handleScheduledObservations(Map<String, Object> row, String qcstate, String orderTasks) throws SQLException, BatchValidationException, QueryUpdateServiceException, DuplicateKeyException
    {
        Date scheduledDate = ConvertHelper.convert(row.get("scheduledDate"), Date.class);
        Date date = ConvertHelper.convert(row.get("date"), Date.class);
        String category = ConvertHelper.convert(row.get("category"), String.class);
        String observation = ConvertHelper.convert(row.get("observation"), String.class);
        String performedBy = ConvertHelper.convert(row.get("performedBy"), String.class);
        String taskid = ConvertHelper.convert(row.get("taskid"), String.class);
        String id = ConvertHelper.convert(row.get("Id"), String.class);

        // Get this animal's observation orders for these tasks. An order taskid is shared by every animal
        // ordered in the same session, so without the animal filter the entry spills onto those animals too.
        TableInfo ti = getTableInfo("study", "observationOrdersByDate");
        SimpleFilter filter = new SimpleFilter(FieldKey.fromString("taskid"), orderTasks, CompareType.IN);
        filter.addCondition(FieldKey.fromString("category"), category);
        filter.addCondition(FieldKey.fromString("date"), scheduledDate);
        filter.addCondition(FieldKey.fromString("animalId"), id);
        TableSelector ts = new TableSelector(ti, PageFlowUtil.set("category","caseId","animalId","area","objectid","type","taskid"), filter, null);
        ts.setNamedParameters(Map.of("StartDate", scheduledDate, "NumDays", "1"));

        // The view LEFT JOINs clinical_observations, so an order repeats once per observation already recorded for it.
        Map<String, Map<String, Object>> ordersById = new LinkedHashMap<>();
        for (Map<String, Object> order : ts.getMapArray())
            ordersById.putIfAbsent(ConvertHelper.convert(order.get("objectid"), String.class), order);

        if (ordersById.isEmpty())
            return null;

        SimpleFilter observedFilter = new SimpleFilter(FieldKey.fromString("orderId"), ordersById.keySet(), CompareType.IN);
        observedFilter.addCondition(FieldKey.fromString("scheduledDate"), scheduledDate);
        Set<String> observedOrderIds = new HashSet<>(new TableSelector(getTableInfo("study", "clinical_observations"), Collections.singleton("orderId"), observedFilter, null).getArrayList(String.class));

        List<Map<String, Object>> orders = ordersById.entrySet().stream()
                .filter(e -> !observedOrderIds.contains(e.getKey()))
                .map(Map.Entry::getValue)
                .collect(Collectors.toList());

        // Every order in this slot is already observed; link the entry to the first so it is not left orphaned.
        if (orders.isEmpty())
            orders.add(ordersById.values().iterator().next());

        Map<String, Object> triggerOrder = null;

        for (int i = 0; i < orders.size(); i++)
        {
            Map<String, Object> order = orders.get(i);

            // Group every entry by the originating order's taskid into a new task per group.
            String orderTaskId = ConvertHelper.convert(order.get("taskid"), String.class);
            String groupTaskId = resolveGroupTaskId(orderTaskId, taskid, qcstate);

            // First order we find will fill out the information in the row passing through the trigger
            if (i == 0)
            {
                triggerOrder = new HashMap<>();
                triggerOrder.put("caseId", order.get("caseId"));
                triggerOrder.put("area", order.get("area"));
                triggerOrder.put("orderId", order.get("objectid"));
                triggerOrder.put("type", order.get("type"));
                triggerOrder.put("taskId", groupTaskId);
                continue;
            }

            // If there are multiple treatment orders that match insert the others here
            Map<String, Object> obsRow = new CaseInsensitiveHashMap<>();
            obsRow.put("caseId", order.get("caseId"));
            obsRow.put("category", order.get("category"));
            obsRow.put("date", date);
            obsRow.put("qcstate", qcstate);
            obsRow.put("Id", order.get("animalId"));
            obsRow.put("scheduledDate", scheduledDate);
            obsRow.put("area", order.get("area"));
            obsRow.put("observation", observation);
            obsRow.put("remark", row.get("remark"));
            obsRow.put("performedBy", performedBy);
            obsRow.put("orderId", order.get("objectid"));
            obsRow.put("observationGroupId", row.get("observationGroupId"));
            obsRow.put("type", order.get("type"));
            obsRow.put("taskid", groupTaskId);

            List<Map<String, Object>> rows = new ArrayList<>();
            rows.add(obsRow);

            BatchValidationException errors = new BatchValidationException();
            TableInfo obsTi = getTableInfo("study", "clinical_observations");
            obsTi.getUpdateService().insertRows(_user, _container, rows, errors, null, getExtraContext());
            if (errors.hasErrors())
                throw errors;
        }

        return triggerOrder;
    }

    // Each row in a scheduled entry's group sits on its own order's task, so an edit to any of them is carried onto the rest.
    public void updateScheduledObservationGroup(Map<String, Object> row, Map<String, Object> oldRow, String qcstate) throws SQLException, BatchValidationException, QueryUpdateServiceException, InvalidKeyException
    {
        Map<String, Object> newValues = new CaseInsensitiveHashMap<>(row);
        Map<String, Object> oldValues = new CaseInsensitiveHashMap<>(oldRow);
        String objectId = ConvertHelper.convert(oldValues.get("objectid"), String.class);
        String taskId = ConvertHelper.convert(newValues.get("taskid"), String.class);
        String groupId = ConvertHelper.convert(oldValues.get("observationGroupId"), String.class);

        SimpleFilter filter = new SimpleFilter(FieldKey.fromString("objectid"), objectId, CompareType.NEQ);
        // Rows on this row's own task are saved by this same batch; pushing to them lets whichever is saved last overwrite the rest.
        if (taskId != null)
            filter.addCondition(FieldKey.fromString("taskid"), taskId, CompareType.NEQ_OR_NULL);
        if (groupId != null)
            filter.addCondition(FieldKey.fromString("observationGroupId"), groupId);
        else
            addPreviousValueConditions(filter, oldValues);

        TableInfo obsTi = getTableInfo("study", "clinical_observations");
        List<Map<String, Object>> copies = new ArrayList<>(new TableSelector(obsTi, PageFlowUtil.set("objectid", "taskid"), filter, null).getMapCollection());
        if (copies.isEmpty())
            return;

        // Carry only what this row changed, so an untouched row later in the batch can't revert another row's edit.
        Map<String, Object> changed = new CaseInsensitiveHashMap<>();
        for (String col : List.of("date", "observation", "remark", "performedBy"))
        {
            Object newValue = col.equals("date") ? ConvertHelper.convert(newValues.get(col), Date.class) : newValues.get(col);
            Object oldValue = col.equals("date") ? ConvertHelper.convert(oldValues.get(col), Date.class) : oldValues.get(col);
            if (!Objects.equals(newValue, oldValue))
                changed.put(col, newValue);
        }

        List<Map<String, Object>> obsRows = copies.stream().map(copy -> {
            Map<String, Object> obsRow = new CaseInsensitiveHashMap<>(changed);
            obsRow.put("objectid", copy.get("objectid"));
            obsRow.put("qcstate", qcstate);
            return obsRow;
        }).collect(Collectors.toList());
        BatchValidationException errors = new BatchValidationException();
        Objects.requireNonNull(obsTi.getUpdateService()).updateRows(_user, _container, obsRows, null, errors, null, getExtraContext());
        if (errors.hasErrors())
            throw errors;

        // A copy's task can also hold weights or unscheduled entries, so move it only once every record on it has reached this QC state.
        TableInfo studyData = getTableInfo("study", "StudyData");
        Integer qcRowId = ConvertHelper.convert(qcstate, Integer.class);
        List<Map<String, Object>> taskRows = copies.stream()
                .map(copy -> ConvertHelper.convert(copy.get("taskid"), String.class))
                .filter(copyTaskId -> copyTaskId != null && !copyTaskId.equals(taskId))
                .distinct()
                .filter(copyTaskId -> {
                    SimpleFilter pending = new SimpleFilter(FieldKey.fromString("taskid"), copyTaskId);
                    pending.addCondition(FieldKey.fromString("QCState"), qcRowId, CompareType.NEQ_OR_NULL);
                    return !new TableSelector(studyData, pending, null).exists();
                })
                .map(copyTaskId -> {
                    Map<String, Object> taskRow = new CaseInsensitiveHashMap<>();
                    taskRow.put("taskid", copyTaskId);
                    taskRow.put("qcstate", qcstate);
                    return taskRow;
                })
                .collect(Collectors.toList());
        if (!taskRows.isEmpty())
            Objects.requireNonNull(getTableInfo("ehr", "tasks").getUpdateService()).updateRows(_user, _container, taskRows, null, errors, null, getExtraContext());
        if (errors.hasErrors())
            throw errors;
    }

    // Rows saved before observationGroupId existed are only recognizable as copies by carrying the entry's previous values. oldRow carries no QCState rowid, so QC is not matched.
    private void addPreviousValueConditions(SimpleFilter filter, Map<String, Object> oldValues)
    {
        for (String col : List.of("Id", "category", "scheduledDate", "date", "observation", "performedBy"))
        {
            Object value = oldValues.get(col);
            if (value == null)
                filter.addCondition(FieldKey.fromString(col), null, CompareType.ISBLANK);
            else
                filter.addCondition(FieldKey.fromString(col), col.equalsIgnoreCase("date") || col.equalsIgnoreCase("scheduledDate") ? ConvertHelper.convert(value, Date.class) : value);
        }
    }

    // Deleting any row of a scheduled entry's group removes the rest, and any task a copy leaves empty, which would otherwise linger in My Tasks.
    public void deleteScheduledObservationGroup(String groupId, String objectId, String taskId) throws SQLException, BatchValidationException, QueryUpdateServiceException, InvalidKeyException
    {
        TableInfo obsTi = getTableInfo("study", "clinical_observations");
        SimpleFilter filter = new SimpleFilter(FieldKey.fromString("observationGroupId"), groupId);
        filter.addCondition(FieldKey.fromString("objectid"), objectId, CompareType.NEQ);
        List<Map<String, Object>> copies = new ArrayList<>(new TableSelector(obsTi, PageFlowUtil.set("objectid", "taskid"), filter, null).getMapCollection());
        if (copies.isEmpty())
            return;

        List<Map<String, Object>> keys = copies.stream()
                .map(copy -> {
                    Map<String, Object> key = new CaseInsensitiveHashMap<>();
                    key.put("objectid", copy.get("objectid"));
                    return key;
                })
                .collect(Collectors.toList());
        Objects.requireNonNull(obsTi.getUpdateService()).deleteRows(_user, _container, keys, null, getExtraContext());

        // The deleted row's own task is left to whoever deleted it; StudyData spans every dataset, so a task with weights or other rows is kept.
        TableInfo studyData = getTableInfo("study", "StudyData");
        List<Map<String, Object>> emptyTasks = copies.stream()
                .map(copy -> ConvertHelper.convert(copy.get("taskid"), String.class))
                .filter(copyTaskId -> copyTaskId != null && !copyTaskId.equals(taskId))
                .distinct()
                .filter(copyTaskId -> !new TableSelector(studyData, new SimpleFilter(FieldKey.fromString("taskid"), copyTaskId), null).exists())
                .map(copyTaskId -> {
                    Map<String, Object> taskKey = new CaseInsensitiveHashMap<>();
                    taskKey.put("taskid", copyTaskId);
                    return taskKey;
                })
                .collect(Collectors.toList());
        if (!emptyTasks.isEmpty())
            Objects.requireNonNull(getTableInfo("ehr", "tasks").getUpdateService()).deleteRows(_user, _container, emptyTasks, null, getExtraContext());
    }

    /**
     * Resets the per-batch grouping map. Called from the clinical_observations onInit trigger so no
     * grouping state can leak between save batches.
     */
    public void clearScheduledObsTaskMap()
    {
        _scheduledObsTaskMap.clear();
    }

    /**
     * Resolves the task that a scheduled observation entry should be grouped under, keyed by the
     * originating observation order's taskid. The first distinct order taskid seen in a save batch
     * reuses the form's own task ({@code formTaskId}); each subsequent distinct order taskid gets a
     * freshly created task that clones the form task. This groups all observations that came from the
     * same order under one task, with a new task per additional group, while reusing the form's task
     * for the first group so it is not left empty.
     */
    private String resolveGroupTaskId(String orderTaskId, String formTaskId, String qcstate) throws SQLException, BatchValidationException, QueryUpdateServiceException, DuplicateKeyException
    {
        // Defensive: an order with no taskid can't be grouped, so fall back to the form's task.
        if (orderTaskId == null)
            return formTaskId;

        if (_scheduledObsTaskMap.containsKey(orderTaskId))
            return _scheduledObsTaskMap.get(orderTaskId);

        // Reuse the form's already-created task for the first group; create new tasks for the rest.
        String groupTaskId = _scheduledObsTaskMap.isEmpty() ? formTaskId : createTaskFromForm(formTaskId, qcstate);
        _scheduledObsTaskMap.put(orderTaskId, groupTaskId);
        return groupTaskId;
    }

    /**
     * Creates a new ehr.tasks record for a group of scheduled observations, cloning the form's task
     * ({@code formTaskId}) so the new task carries the same title/form/category/etc. Returns the new taskid.
     */
    private String createTaskFromForm(String formTaskId, String qcstate) throws SQLException, BatchValidationException, QueryUpdateServiceException, DuplicateKeyException
    {
        String newTaskId = new GUID().toString();
        TableInfo tasksTi = getTableInfo("ehr", "tasks");

        Map<String, Object> formTask = null;
        if (formTaskId != null)
        {
            SimpleFilter filter = new SimpleFilter(FieldKey.fromString("taskid"), formTaskId);
            formTask = new TableSelector(tasksTi, PageFlowUtil.set("title", "formtype", "category", "qcstate", "assignedto", "duedate", "caseid", "description"), filter, null).getMap();
        }

        Map<String, Object> taskRow = new CaseInsensitiveHashMap<>();
        taskRow.put("taskid", newTaskId);
        if (formTask != null)
        {
            taskRow.put("title", formTask.get("title"));
            taskRow.put("formtype", formTask.get("formtype"));
            taskRow.put("category", formTask.get("category"));
            taskRow.put("qcstate", formTask.get("qcstate"));
            taskRow.put("assignedto", formTask.get("assignedto"));
            taskRow.put("duedate", formTask.get("duedate"));
            taskRow.put("caseid", formTask.get("caseid"));
            taskRow.put("description", formTask.get("description"));
        }
        else
        {
            // Fallback if the form task is not visible yet: populate the required non-null columns.
            taskRow.put("title", "Clinical Observations");
            taskRow.put("category", "task");
            taskRow.put("formtype", NBRIClinicalObservationsFormType.NAME);
            taskRow.put("qcstate", qcstate);
            taskRow.put("assignedto", _user.getUserId());
        }

        List<Map<String, Object>> rows = new ArrayList<>();
        rows.add(taskRow);

        BatchValidationException errors = new BatchValidationException();
        tasksTi.getUpdateService().insertRows(_user, _container, rows, errors, null, getExtraContext());
        if (errors.hasErrors())
            throw errors;

        return newTaskId;
    }

    public boolean validateHousing(String id, String cage, Date date)
    {
        if (id == null || cage == null || date == null)
            return true;

        TableInfo ti = getTableInfo("study", "Housing");
        SimpleFilter filter = new SimpleFilter(FieldKey.fromString("Id"), id);
        filter.addCondition(FieldKey.fromString("cage"), cage, CompareType.EQUAL);

        Date updatedDate = ConvertHelper.convert(date, Date.class);
        updatedDate = DateUtils.addMinutes(updatedDate, 1);  // temp fix
        filter.addCondition(FieldKey.fromString("date"), updatedDate, CompareType.LTE);
        filter.addClause(new SimpleFilter.OrClause(new CompareType.EqualsCompareClause(FieldKey.fromString("enddate"), CompareType.GT, date), new CompareType.CompareClause(FieldKey.fromString("enddate"), CompareType.ISBLANK, null)));
        filter.addCondition(FieldKey.fromString("qcstate/publicdata"), true, CompareType.EQUAL);

        TableSelector ts = new TableSelector(ti, Collections.singleton("Id"), filter, null);
        return ts.exists();
    }

    public void reportDataChange(String schema, String query, final List<String> ids)
    {
        EHRDemographicsService.get().reportDataChange(_container, schema, query, ids);
    }

    public Object getFormularyForDrug(String drugCode) throws SQLException
    {
        if (_cachedDrugFormulary.containsKey(drugCode))
            return _cachedDrugFormulary.get(drugCode);

        TableInfo ti = getTableInfo("ehr_lookups", "drug_defaults");
        SimpleFilter filter = new SimpleFilter(FieldKey.fromString("code"), drugCode);
        TableSelector ts = new TableSelector(ti, PageFlowUtil.set("code", "amount_max"), filter, null);
        Map<String, Object> drugFormulary = new HashMap<>();
        try (Results rs = ts.getResults())
        {
            for (Map<String, Object> r : rs)
            {
                drugFormulary.put("code", r.get("code"));
                drugFormulary.put("maxAmount", r.get("amount_max"));
            }
        }

        _cachedDrugFormulary.put(drugCode, drugFormulary);
        return drugFormulary;
    }

    public boolean isTreatmentOrderEntered(String treatmentid, String date)
    {
        TableInfo ti = getTableInfo("study", "drug");
        SimpleFilter filter = new SimpleFilter(FieldKey.fromString("treatmentid"), treatmentid);
        filter.addCondition(FieldKey.fromString("scheduledDate"), ConvertHelper.convert(date, Date.class), CompareType.EQUAL);
        TableSelector ts = new TableSelector(ti, PageFlowUtil.set("objectid"), filter, null);

        return ts.exists();
    }

    public boolean isProcedureOrderEntered(String orderid)
    {
        TableInfo ti = getTableInfo("study", "prc_order");
        SimpleFilter filter = new SimpleFilter(FieldKey.fromString("objectid"), orderid);
        TableSelector ts = new TableSelector(ti, PageFlowUtil.set("qcstate"), filter, null);
        List<Integer> qcstates = ts.getArrayList(Integer.class);
        if (qcstates.isEmpty() || qcstates.getFirst() == null)
            return false;

        return EHRService.get().getQCStates(_container).get("Completed").getRowId() == qcstates.getFirst();
    }

    public void markProcedureOrderComplete(List<String> orderids)
    {
        TableInfo ti = getTableInfo("study", "prc_order");
        List<Map<String, Object>> rows = new ArrayList<>();
        for (String orderid : orderids)
        {
            Map<String, Object> r = new HashMap<>();
            r.put("objectid", orderid);
            r.put("qcstate", EHRService.get().getQCStates(_container).get("Completed").getRowId());
            rows.add(r);
        }

        try
        {
            ti.getUpdateService().updateRows(_user, _container, rows, null, null, getExtraContext());
        }
        catch (Exception e)
        {
            _log.error("Error marking procedure order complete", e);
        }
    }

    public void updateProcedureOrdersToCompleted(List<String> ids)
    {
        if (ids == null || ids.size() < 1) // Native array doesn't support isEmpty
        {
            _log.warn("No IDs provided to updateProcedureOrdersToCompleted");
            return;
        }

        TableInfo ti = getTableInfo("study", "prc_order");

        // Get the QC state IDs for "Request: Approved" and "Completed"
        Integer approvedQcStateId = EHRService.get().getQCStates(_container).get(EHRService.QCSTATES.RequestApproved.getLabel()).getRowId();
        Integer completedQcStateId = EHRService.get().getQCStates(_container).get(EHRService.QCSTATES.Completed.getLabel()).getRowId();

        // Query for rows matching the IDs and having "Request: Approved" status
        SimpleFilter filter = new SimpleFilter(FieldKey.fromString("Id"), ids, CompareType.IN);
        filter.addCondition(FieldKey.fromString("qcstate"), approvedQcStateId, CompareType.EQUAL);

        TableSelector ts = new TableSelector(ti, PageFlowUtil.set("objectid"), filter, null);
        Map<String, Object>[] results = ts.getMapArray();

        if (results.length == 0)
        {
            _log.info("No Procedure Orders found with 'Request: Approved' status for the provided IDs");
            return;
        }

        // Build the update rows
        List<Map<String, Object>> rows = new ArrayList<>();
        for (Map<String, Object> result : results)
        {
            Map<String, Object> row = new HashMap<>();
            row.put("objectid", result.get("objectid"));
            row.put("qcstate", completedQcStateId);
            rows.add(row);
        }

        try
        {
            ti.getUpdateService().updateRows(_user, _container, rows, null, null, getExtraContext());
            _log.info("Successfully updated {} prc_order rows to 'Completed' status", rows.size());
        }
        catch (Exception e)
        {
            _log.error("Error updating prc_order rows to completed", e);
        }
    }

    public void sendPregnancyOutcomeNotification(final String animalId, Map<String, Object> row) throws Exception
    {
        //check whether Notification is enabled
        if (!NotificationService.get().isActive(new NBRIPregnancyOutcomeNotification(), _container) || !NotificationService.get().isServiceEnabled())
        {
            _log.info("NBRI Pregnancy Outcome notification service is not enabled, will not send notification.");
            return;
        }

        try (DbScope.Transaction transaction = Objects.requireNonNull(StudyService.get()).getDatasetSchema().getScope().ensureTransaction())
        {
            // Add a post commit task to run provider update in another thread once this transaction is complete.
            transaction.addCommitTask(() ->
                    JobRunner.getDefault().execute(() -> {
                        final Container container = _container;
                        final User user = _user;
                        String subject = "Pregnancy Outcome Notification for: " + animalId;

                        // get recipients
                        Set<UserPrincipal> recipients = NotificationService.get().getRecipients(new NBRIPregnancyOutcomeNotification(), container);
                        if (recipients.isEmpty())
                        {
                            _log.warn("No NBRI recipients set for pregnancy outcome notification, skipping notification");
                            return;
                        }
                        //get pregnancy outcome info
                        Date date = ConvertHelper.convert(row.get("date"), Date.class);
                        String result = ConvertHelper.convert(row.get("result"), String.class);
                        String outcome;
                        try
                        {
                            outcome = getPregnancyResultTitle(result);
                        }
                        catch (SQLException e)
                        {
                            throw new RuntimeException("Unable to find the outcome for value '" + result + "'", e);
                        }

                        //construct html for email notification
                        final StringBuilder html = new StringBuilder();
                        html.append("Pregnancy outcome for animal '").append(PageFlowUtil.filter(animalId)).
                                append("' recorded on '").append(_dateFormat.format(date)).append("': ").
                                append(PageFlowUtil.filter(outcome)).append("<br><br>");

                        //append animal details
                        appendAnimalDetails(html, animalId, container);

                        // send Pregnancy Outcome notification
                        _log.debug("NBRI Pregnancy Outcome notification job sending email for animal {} in container {}", animalId, container.getPath());
                        TriggerScriptNotification.sendMessage(subject, html.toString(), recipients, container, user);
                    }), DbScope.CommitTaskOption.POSTCOMMIT);

            transaction.commit();
        }
    }

    public String getPregnancyResultTitle(String val) throws SQLException
    {
        TableInfo ti = getTableInfo("ehr_lookups", "pregnancy_result");
        SimpleFilter filter = new SimpleFilter(FieldKey.fromString("value"), val);
        TableSelector ts = new TableSelector(ti, PageFlowUtil.set("value", "title"), filter, null);
        String title = null;
        try (Results rs = ts.getResults())
        {
            for (Map<String, Object> r : rs)
            {
                String value = ConvertHelper.convert(r.get("value"), String.class);

                if (null != value && value.equals(val))
                {
                    title = ConvertHelper.convert(r.get("title"), String.class);
                }
            }
        }
        return title;
    }

    public @Nullable String validateDailyHealthCode(String code)
    {
        SimpleFilter filter = new SimpleFilter(FieldKey.fromString("code"), code);
        Boolean enabled = new TableSelector(getTableInfo("nbri_ehr", "dailyHealthCode"), Collections.singleton("enabled"), filter, null).getObject(Boolean.class);
        if (enabled == null)
            return "Unknown daily health code: " + code;
        if (!enabled)
            return "Daily health code " + code + " is retired";
        return null;
    }

    public boolean isAnimalAlive(String id)
    {
        SimpleFilter filter = new SimpleFilter(FieldKey.fromString("Id"), id);
        filter.addCondition(FieldKey.fromString("calculated_status"), "Alive");
        return new TableSelector(getTableInfo("study", "demographics"), Collections.singleton("Id"), filter, null).exists();
    }

    public boolean isDailyHealthEntrySaved(String logEntryId)
    {
        return new TableSelector(getTableInfo("study", "dailyHealthLog"), Collections.singleton("logEntryId"),
                new SimpleFilter(FieldKey.fromString("logEntryId"), logEntryId), null).exists();
    }

    // Scanners send building, room name and an optional cage; NBRI keys a room as building-name and a cage as room-cage.
    public @Nullable String validateDailyHealthLocation(String id, Object dateValue, @Nullable Object area, @Nullable Object enclosure, @Nullable Object cage)
    {
        Date date = ConvertHelper.convert(dateValue, Date.class);
        String building = StringUtils.trimToNull(ConvertHelper.convert(area, String.class));
        String roomName = StringUtils.trimToNull(ConvertHelper.convert(enclosure, String.class));
        String cageName = StringUtils.trimToNull(ConvertHelper.convert(cage, String.class));
        if (id == null || date == null)
            return null;
        if (building == null || roomName == null)
            return "A location needs both an area and an enclosure";

        String room = building + "-" + roomName;
        String location = cageName == null ? room : room + "-" + cageName;

        SimpleFilter filter = new SimpleFilter(FieldKey.fromString("Id"), id);
        filter.addCondition(FieldKey.fromString(cageName == null ? "room" : "cage"), location);
        filter.addCondition(FieldKey.fromString("date"), date, CompareType.LTE);
        filter.addClause(new SimpleFilter.OrClause(new CompareType.EqualsCompareClause(FieldKey.fromString("enddate"), CompareType.GT, date), new CompareType.CompareClause(FieldKey.fromString("enddate"), CompareType.ISBLANK, null)));
        filter.addCondition(FieldKey.fromString("qcstate/publicdata"), true);
        if (new TableSelector(getTableInfo("study", "housing"), Collections.singleton("Id"), filter, null).exists())
            return null;

        return id + " was not housed in " + location + " on " + _dateFormat.format(date);
    }

    /**
     * Defers the entry checks to just before the transaction commits. A form save sends its updates and deletes as
     * separate commands, so only then are rows edited together (e.g. one removed, another renumbered) final.
     * The task must not open a transaction while the outer commit is in progress: no writes, and no query over the
     * dataset (that lazily reloads its storage table in a transaction), so it reads the storage table resolved here.
     */
    public void queueDailyHealthEntryChecks(List<String> logEntryIds)
    {
        Study study = StudyService.get().getStudy(_container);
        Dataset dataset = study == null ? null : study.getDatasetByName("dailyHealthLog");
        if (dataset == null)
            return;

        TableInfo table = StorageProvisioner.createTableInfo(dataset.getDomain());
        DailyHealthCommitTask task = new DailyHealthCommitTask(_container.getId(), table);
        task.add(logEntryIds);
        DailyHealthCommitTask queued = table.getSchema().getScope().addCommitTask(task, DbScope.CommitTaskOption.PRECOMMIT);
        if (queued != task)
            queued.add(logEntryIds);
    }

    /** One per container per transaction; equality on the container lets later saves in the transaction join the queued task. */
    private static class DailyHealthCommitTask implements Runnable
    {
        private final String _containerId;
        private final TableInfo _table;
        private final Set<String> _logEntryIds = new LinkedHashSet<>();

        DailyHealthCommitTask(String containerId, TableInfo table)
        {
            _containerId = containerId;
            _table = table;
        }

        void add(List<String> logEntryIds)
        {
            _logEntryIds.addAll(logEntryIds);
        }

        @Override
        public void run()
        {
            List<String> errors = validateDailyHealthEntries(_table, new ArrayList<>(_logEntryIds));
            if (!errors.isEmpty())
                throw new RuntimeValidationException(String.join("; ", errors));
        }

        @Override
        public boolean equals(Object o)
        {
            return o instanceof DailyHealthCommitTask other && _containerId.equals(other._containerId);
        }

        @Override
        public int hashCode()
        {
            return Objects.hash(DailyHealthCommitTask.class, _containerId);
        }
    }

    /** Runs after the whole save has landed, so rows edited together (e.g. swapped sort orders) are judged on their final values. */
    private static List<String> validateDailyHealthEntries(TableInfo storageTable, List<String> logEntryIds)
    {
        List<String> errors = new ArrayList<>();
        Map<String, List<Map<String, Object>>> entries = new TableSelector(storageTable,
                PageFlowUtil.set("logEntryId", "participantid", "date", "performedby", "taskid", "sortOrder"),
                new SimpleFilter(FieldKey.fromString("logEntryId"), logEntryIds, CompareType.IN), null)
                .getMapCollection().stream()
                .map(row -> (Map<String, Object>) new CaseInsensitiveHashMap<>(row))
                .collect(Collectors.groupingBy(row -> ConvertHelper.convert(row.get("logEntryId"), String.class), LinkedHashMap::new, Collectors.toList()));

        entries.forEach((logEntryId, rows) -> {
            Set<Integer> sortOrders = new HashSet<>();
            rows.stream()
                    .map(row -> ConvertHelper.convert(row.get("sortOrder"), Integer.class))
                    .filter(sortOrder -> !sortOrders.add(sortOrder))
                    .distinct()
                    .forEach(sortOrder -> errors.add("Log entry " + logEntryId + " has more than one row with sort order " + sortOrder));

            boolean consistent = rows.stream().map(row -> row.get("participantid")).distinct().count() == 1
                    && rows.stream().map(row -> ConvertHelper.convert(row.get("date"), Date.class)).distinct().count() == 1
                    && rows.stream().map(row -> row.get("performedby")).distinct().count() == 1
                    && rows.stream().map(row -> StringUtils.lowerCase(ConvertHelper.convert(row.get("taskid"), String.class))).distinct().count() == 1;
            if (!consistent)
                errors.add("Every row of log entry " + logEntryId + " must have the same animal, observation date, technician and task");
        });
        return errors;
    }

    // When several codes in one entry map to the same category, a code with this score wins over the others.
    private static final Map<String, String> DAILY_HEALTH_PREFERRED_SCORES = Map.of("Menses", "Heavy mense");

    /**
     * Makes each entry's clinical observations match its codes: one per mapped category, linked by parentid to the row
     * that produced it. Observations whose row was deleted are removed and re-created from a surviving row if still called for.
     * Runs after every command of a save; the last command to touch an entry sees its final rows.
     */
    public void syncDailyHealthObservations(List<String> logEntryIds, List<String> deletedObjectIds) throws SQLException, BatchValidationException, QueryUpdateServiceException, DuplicateKeyException, InvalidKeyException
    {
        Map<String, List<Map<String, Object>>> entries = getDailyHealthRows(logEntryIds);
        Set<String> parentIds = new HashSet<>(deletedObjectIds);
        entries.values().forEach(rows -> rows.forEach(row -> parentIds.add(ConvertHelper.convert(row.get("objectid"), String.class))));
        if (parentIds.isEmpty())
            return;

        Map<String, String[]> mappings = new HashMap<>();
        SimpleFilter mappedFilter = new SimpleFilter(FieldKey.fromString("observationCategory"), null, CompareType.NONBLANK);
        new TableSelector(getTableInfo("nbri_ehr", "dailyHealthCode"), PageFlowUtil.set("code", "observationCategory", "observationScore"), mappedFilter, null).forEachMap(code ->
                mappings.put((String) code.get("code"), new String[]{(String) code.get("observationCategory"), (String) code.get("observationScore")}));

        TableInfo obsTi = getTableInfo("study", "clinical_observations");
        Map<String, List<Map<String, Object>>> obsByParent = new TableSelector(obsTi,
                PageFlowUtil.set("objectid", "parentid", "Id", "date", "category", "observation", "performedby", "QCState", "taskid"),
                new SimpleFilter(FieldKey.fromString("parentid"), parentIds, CompareType.IN), null)
                .getMapCollection().stream()
                .collect(Collectors.groupingBy(obs -> ConvertHelper.convert(obs.get("parentid"), String.class)));

        List<Map<String, Object>> toDelete = new ArrayList<>();
        List<Map<String, Object>> toUpdate = new ArrayList<>();
        List<Map<String, Object>> toInsert = new ArrayList<>();

        deletedObjectIds.forEach(objectId -> obsByParent.getOrDefault(objectId, List.of()).forEach(obs -> toDelete.add(obsKey(obs))));

        for (List<Map<String, Object>> rows : entries.values())
        {
            // category -> the row whose code supplies it
            Map<String, Map<String, Object>> wanted = new LinkedHashMap<>();
            for (Map<String, Object> row : rows)
            {
                String[] mapping = mappings.get(ConvertHelper.convert(row.get("code"), String.class));
                if (mapping == null)
                    continue;
                Map<String, Object> current = wanted.get(mapping[0]);
                String preferred = DAILY_HEALTH_PREFERRED_SCORES.get(mapping[0]);
                if (current == null || (preferred != null && preferred.equals(mapping[1]) && !preferred.equals(mappings.get((String) current.get("code"))[1])))
                    wanted.put(mapping[0], row);
            }

            Map<String, Map<String, Object>> existingByCategory = new HashMap<>();
            for (Map<String, Object> row : rows)
            {
                for (Map<String, Object> obs : obsByParent.getOrDefault(ConvertHelper.convert(row.get("objectid"), String.class), List.of()))
                {
                    String category = ConvertHelper.convert(obs.get("category"), String.class);
                    if (wanted.containsKey(category) && !existingByCategory.containsKey(category))
                        existingByCategory.put(category, obs);
                    else
                        toDelete.add(obsKey(obs));
                }
            }

            wanted.forEach((category, row) -> {
                String score = mappings.get((String) row.get("code"))[1];
                Map<String, Object> obsRow = new CaseInsensitiveHashMap<>();
                obsRow.put("Id", row.get("Id"));
                obsRow.put("date", row.get("date"));
                obsRow.put("category", category);
                obsRow.put("observation", score);
                obsRow.put("performedby", row.get("performedby"));
                obsRow.put("QCState", row.get("QCState"));
                obsRow.put("taskid", row.get("taskid"));
                obsRow.put("parentid", row.get("objectid"));

                Map<String, Object> existing = existingByCategory.get(category);
                if (existing == null)
                {
                    obsRow.put("type", "Behavior".equals(getObservationTypeCategory(category)) ? "Behavior" : "Clinical");
                    toInsert.add(obsRow);
                }
                else if (!obsMatches(existing, obsRow))
                {
                    obsRow.put("objectid", existing.get("objectid"));
                    toUpdate.add(obsRow);
                }
            });
        }

        QueryUpdateService qus = Objects.requireNonNull(obsTi.getUpdateService());
        BatchValidationException errors = new BatchValidationException();
        if (!toDelete.isEmpty())
            qus.deleteRows(_user, _container, toDelete, null, getExtraContext());
        if (!toUpdate.isEmpty())
            qus.updateRows(_user, _container, toUpdate, null, errors, null, getExtraContext());
        if (!errors.hasErrors() && !toInsert.isEmpty())
            qus.insertRows(_user, _container, toInsert, errors, null, getExtraContext());
        if (errors.hasErrors())
            throw errors;
    }

    private static Map<String, Object> obsKey(Map<String, Object> obs)
    {
        Map<String, Object> key = new CaseInsensitiveHashMap<>();
        key.put("objectid", obs.get("objectid"));
        return key;
    }

    private static boolean obsMatches(Map<String, Object> existing, Map<String, Object> wanted)
    {
        return List.of("Id", "category", "observation", "performedby", "QCState", "taskid", "parentid").stream()
                .allMatch(col -> Objects.equals(ConvertHelper.convert(existing.get(col), String.class), ConvertHelper.convert(wanted.get(col), String.class)))
                && Objects.equals(ConvertHelper.convert(existing.get("date"), Date.class), ConvertHelper.convert(wanted.get("date"), Date.class));
    }

    /** The saved rows of each log entry, in sort order. */
    private Map<String, List<Map<String, Object>>> getDailyHealthRows(List<String> logEntryIds)
    {
        if (logEntryIds.isEmpty())
            return Map.of();

        return new TableSelector(getTableInfo("study", "dailyHealthLog"),
                PageFlowUtil.set("objectid", "logEntryId", "Id", "date", "performedby", "sortOrder", "code", "QCState", "taskid"),
                new SimpleFilter(FieldKey.fromString("logEntryId"), logEntryIds, CompareType.IN), new Sort("sortOrder"))
                .getMapCollection().stream()
                .collect(Collectors.groupingBy(row -> ConvertHelper.convert(row.get("logEntryId"), String.class), LinkedHashMap::new, Collectors.toList()));
    }
    /** Alerts for the entries this save touched, from a background job once the whole save has committed. */
    public void queueDailyHealthUrgentNotifications(List<String> logEntryIds)
    {
        if (!NotificationService.get().isServiceEnabled() || !NotificationService.get().isActive(new NBRIDailyHealthUrgentNotification(), _container))
            return;

        DailyHealthUrgentTask task = new DailyHealthUrgentTask();
        task.add(logEntryIds);
        DailyHealthUrgentTask queued = Objects.requireNonNull(StudyService.get()).getDatasetSchema().getScope().addCommitTask(task, DbScope.CommitTaskOption.POSTCOMMIT);
        if (queued != task)
            queued.add(logEntryIds);
    }

    /** One per container and user per transaction; that equality lets later saves in the transaction join the queued task. */
    private class DailyHealthUrgentTask implements Runnable
    {
        private final Set<String> _logEntryIds = new LinkedHashSet<>();

        void add(List<String> logEntryIds)
        {
            _logEntryIds.addAll(logEntryIds);
        }

        @Override
        public void run()
        {
            List<String> logEntryIds = new ArrayList<>(_logEntryIds);
            JobRunner.getDefault().execute(() -> sendDailyHealthUrgentNotification(logEntryIds));
        }

        private String containerId()
        {
            return _container.getId();
        }

        private int userId()
        {
            return _user.getUserId();
        }

        @Override
        public boolean equals(Object o)
        {
            return o instanceof DailyHealthUrgentTask other && containerId().equals(other.containerId()) && userId() == other.userId();
        }

        @Override
        public int hashCode()
        {
            return Objects.hash(DailyHealthUrgentTask.class, containerId(), userId());
        }
    }

    private record DailyHealthUrgentGroup(int rowId, String name, String description, List<String> codes) {}

    private record DailyHealthUrgentMatch(DailyHealthUrgentGroup group, List<Map<String, Object>> rows) {}

    private void sendDailyHealthUrgentNotification(List<String> logEntryIds)
    {
        try
        {
            Set<UserPrincipal> recipients = NotificationService.get().getRecipients(new NBRIDailyHealthUrgentNotification(), _container);
            if (recipients.isEmpty())
            {
                _log.warn("No NBRI recipients set for the daily health urgent alert, skipping notification");
                return;
            }

            List<DailyHealthUrgentGroup> groups = getDailyHealthUrgentGroups();
            if (groups.isEmpty())
                return;

            // Claims commit only once the email is sent, so a failed send lets the entry alert on its next save.
            try (DbScope.Transaction transaction = NBRI_EHRSchema.getInstance().getSchema().getScope().ensureTransaction())
            {
                List<DailyHealthUrgentMatch> matches = new ArrayList<>();
                getCompletedDailyHealthRows(logEntryIds).forEach((logEntryId, rows) -> {
                    List<String> codes = rows.stream().map(row -> ConvertHelper.convert(row.get("code"), String.class)).toList();
                    groups.stream()
                            .filter(group -> containsInOrder(codes, group.codes()) && claimDailyHealthUrgentAlert(logEntryId, group.rowId()))
                            .forEach(group -> matches.add(new DailyHealthUrgentMatch(group, rows)));
                });
                if (matches.isEmpty())
                    return;

                _log.debug("NBRI daily health urgent alert sending {} match(es) in container {}", matches.size(), _container.getPath());
                if (TriggerScriptNotification.sendMessage(getDailyHealthUrgentSubject(matches), getDailyHealthUrgentHtml(matches).toString(), recipients, _container, _user))
                    transaction.commit();
            }
        }
        catch (Exception e)
        {
            _log.error("Unable to send the daily health urgent alert in " + _container.getPath(), e);
        }
    }

    /** Enabled groups that have codes, each with its codes in sort order. */
    private List<DailyHealthUrgentGroup> getDailyHealthUrgentGroups()
    {
        Map<Integer, List<String>> codesByGroup = new HashMap<>();
        new TableSelector(getTableInfo(NBRI_EHRSchema.NAME, "dailyHealthUrgentGroupCode"), PageFlowUtil.set("groupId", "code"), null, new Sort("groupId,sortOrder"))
                .forEachMap(row -> codesByGroup.computeIfAbsent(ConvertHelper.convert(row.get("groupId"), Integer.class), _ -> new ArrayList<>())
                        .add(ConvertHelper.convert(row.get("code"), String.class)));

        List<DailyHealthUrgentGroup> groups = new ArrayList<>();
        new TableSelector(getTableInfo(NBRI_EHRSchema.NAME, "dailyHealthUrgentGroup"), PageFlowUtil.set("rowid", "name", "description"),
                new SimpleFilter(FieldKey.fromString("enabled"), true), new Sort("name"))
                .forEachMap(row -> {
                    Integer rowId = ConvertHelper.convert(row.get("rowid"), Integer.class);
                    List<String> codes = codesByGroup.get(rowId);
                    if (rowId != null && codes != null)
                        groups.add(new DailyHealthUrgentGroup(rowId, (String) row.get("name"), (String) row.get("description"), codes));
                });
        return groups;
    }

    /** The Completed rows of each log entry, in sort order. */
    private Map<String, List<Map<String, Object>>> getCompletedDailyHealthRows(List<String> logEntryIds)
    {
        SimpleFilter filter = new SimpleFilter(FieldKey.fromString("logEntryId"), logEntryIds, CompareType.IN);
        filter.addCondition(FieldKey.fromString("QCState/PublicData"), true);
        return new TableSelector(getTableInfo("study", "dailyHealthLog"),
                PageFlowUtil.set("logEntryId", "Id", "date", "performedby", "sortOrder", "code", "remark"), filter, new Sort("sortOrder"))
                .getMapCollection().stream()
                .collect(Collectors.groupingBy(row -> String.valueOf(row.get("logEntryId")), LinkedHashMap::new, Collectors.toList()));
    }

    /** Whether the wanted codes appear in this order, other codes allowed between them. */
    private static boolean containsInOrder(List<String> codes, List<String> wanted)
    {
        int next = 0;
        for (String code : codes)
        {
            if (next < wanted.size() && wanted.get(next).equalsIgnoreCase(code))
                next++;
        }
        return next == wanted.size();
    }

    /** False when this entry already alerted for the group; the unique key makes concurrent saves claim it only once. */
    private boolean claimDailyHealthUrgentAlert(String logEntryId, int groupId)
    {
        TableInfo table = NBRI_EHRSchema.getInstance().getSchema().getTable("dailyHealthUrgentNotification");
        SQLFragment sql = new SQLFragment("INSERT INTO ").append(table.getSelectName())
                .append(" (logEntryId, groupId, Container, Created, CreatedBy) VALUES (?, ?, ?, ?, ?) ON CONFLICT DO NOTHING")
                .addAll(StringUtils.lowerCase(logEntryId), groupId, _container.getId(), new Date(), _user.getUserId());
        return new SqlExecutor(table.getSchema()).execute(sql) > 0;
    }

    private String getDailyHealthUrgentSubject(List<DailyHealthUrgentMatch> matches)
    {
        String subject = NBRIDailyHealthUrgentNotification.NAME + ": ";
        if (matches.size() == 1)
            return subject + matches.getFirst().rows().getFirst().get("Id") + " - " + matches.getFirst().group().name();

        long entries = matches.stream().map(match -> match.rows().getFirst().get("logEntryId")).distinct().count();
        if (entries == 1)
            return subject + matches.getFirst().rows().getFirst().get("Id") + " - " + matches.size() + " urgent groups";
        return subject + entries + " entries";
    }

    private HtmlString getDailyHealthUrgentHtml(List<DailyHealthUrgentMatch> matches)
    {
        Map<String, String> codeNames = new HashMap<>();
        new TableSelector(getTableInfo(NBRI_EHRSchema.NAME, "dailyHealthCode"), PageFlowUtil.set("code", "name"), null, null)
                .forEachMap(row -> codeNames.put(StringUtils.upperCase((String) row.get("code")), (String) row.get("name")));
        SimpleDateFormat dateTimeFormat = new SimpleDateFormat(LookAndFeelProperties.getInstance(_container).getDefaultDateTimeFormat());

        List<Renderable> rows = new ArrayList<>();
        for (DailyHealthUrgentMatch match : matches)
        {
            Map<String, Object> first = match.rows().getFirst();
            String id = (String) first.get("Id");
            Date date = ConvertHelper.convert(first.get("date"), Date.class);
            String codes = match.rows().stream()
                    .map(row -> {
                        String code = ConvertHelper.convert(row.get("code"), String.class);
                        String name = codeNames.get(StringUtils.upperCase(code));
                        return name == null ? code : code + " (" + name + ")";
                    })
                    .collect(Collectors.joining(", "));
            String remarks = match.rows().stream()
                    .map(row -> StringUtils.trimToNull(ConvertHelper.convert(row.get("remark"), String.class)))
                    .filter(Objects::nonNull)
                    .collect(Collectors.joining("; "));
            String location = getDailyHealthLocation(id, date);
            String entryUrl = new ActionURL("query", "executeQuery", _container)
                    .addParameter("schemaName", "study")
                    .addParameter("query.queryName", "dailyHealthLog")
                    .addParameter("query.logEntryId~eq", (String) first.get("logEntryId"))
                    .getURIString();

            rows.add(TR(
                NotificationHelper.getNotificationGridCell(createHtmlFragment(match.group().name(), BR(), match.group().description())),
                NotificationHelper.getNotificationGridCell(_container, id, null, false, true),
                NotificationHelper.getNotificationGridCell(_container, date == null ? "" : dateTimeFormat.format(date)),
                NotificationHelper.getNotificationGridCell(_container, location == null ? "unknown" : location),
                NotificationHelper.getNotificationGridCell(_container, getTechnicianName(first.get("performedby"))),
                NotificationHelper.getNotificationGridCell(_container, codes),
                NotificationHelper.getNotificationGridCell(_container, remarks),
                NotificationHelper.getNotificationGridCell(A(at(href, entryUrl), "View entry"))));
        }

        return createHtmlFragment(
            "Daily health log entries matched an urgent group:", BR(), BR(),
            TABLE(at(style, "border-collapse: collapse;"),
                NotificationHelper.getHeaderRow(_container, "Urgent Group", "Id", "Observation Date", "Location", "Technician", "Codes", "Remarks", "Entry"),
                rows));
    }

    /** performedby holds a user id; falls back to the stored value when it names no user. */
    private String getTechnicianName(@Nullable Object performedby)
    {
        String value = StringUtils.defaultString(ConvertHelper.convert(performedby, String.class));
        User user = StringUtils.isNumeric(value) ? UserManager.getUser(Integer.parseInt(value)) : null;
        return user == null ? value : user.getDisplayName(_user);
    }

    /** The animal's cage, or room when it had no cage, at the observation date. */
    private @Nullable String getDailyHealthLocation(@Nullable String id, @Nullable Date date)
    {
        if (id == null || date == null)
            return null;

        SimpleFilter filter = new SimpleFilter(FieldKey.fromString("Id"), id);
        filter.addCondition(FieldKey.fromString("date"), date, CompareType.LTE);
        filter.addClause(new SimpleFilter.OrClause(new CompareType.EqualsCompareClause(FieldKey.fromString("enddate"), CompareType.GT, date), new CompareType.CompareClause(FieldKey.fromString("enddate"), CompareType.ISBLANK, null)));
        filter.addCondition(FieldKey.fromString("qcstate/publicdata"), true);
        Map<String, Object> housing = new TableSelector(getTableInfo("study", "housing"), PageFlowUtil.set("room", "cage"), filter, new Sort("-date"))
                .setMaxRows(1).getMap();
        if (housing == null)
            return null;
        return StringUtils.defaultIfBlank((String) housing.get("cage"), (String) housing.get("room"));
    }
}
