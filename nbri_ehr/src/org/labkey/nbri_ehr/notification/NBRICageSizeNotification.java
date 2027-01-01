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
package org.labkey.nbri_ehr.notification;

import org.jetbrains.annotations.Nullable;
import org.labkey.api.data.CompareType;
import org.labkey.api.data.Container;
import org.labkey.api.data.SimpleFilter;
import org.labkey.api.data.Sort;
import org.labkey.api.data.TableInfo;
import org.labkey.api.data.TableSelector;
import org.labkey.api.ehr.notification.AbstractEHRNotification;
import org.labkey.api.ldk.notification.EmailLinks;
import org.labkey.api.module.Module;
import org.labkey.api.query.FieldKey;
import org.labkey.api.query.QueryService;
import org.labkey.api.query.UserSchema;
import org.labkey.api.security.User;
import org.labkey.api.util.DOM.Renderable;
import org.labkey.api.util.HtmlString;
import org.labkey.api.util.PageFlowUtil;
import org.labkey.api.view.ActionURL;
import org.labkey.nbri_ehr.NBRI_EHRSchema;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

import static org.labkey.api.util.DOM.Attribute.style;
import static org.labkey.api.util.DOM.B;
import static org.labkey.api.util.DOM.BR;
import static org.labkey.api.util.DOM.P;
import static org.labkey.api.util.DOM.TABLE;
import static org.labkey.api.util.DOM.at;
import static org.labkey.api.util.DOM.createHtmlFragment;

public class NBRICageSizeNotification extends AbstractEHRNotification
{
    private static final String OUT_OF_SIZE_QUERY = "cageSizeReqsOOS";
    private static final String HIGHLIGHT_STYLE = "background-color:#FF7377";
    private static final String NO_ANIMALS_OUT_OF_COMPLIANCE = "No Animals Out of Cage Size Compliance";

    // DOM.Attribute has no "role"
    private static final List<Map.Entry<Object, Object>> PRESENTATION_TABLE = List.of(Map.entry("role", "presentation"), Map.entry(style, "border-collapse: collapse;"));

    public NBRICageSizeNotification(Module owner)
    {
        super(owner);
    }

    @Override
    public String getName()
    {
        return "Cage Size Notification";
    }

    @Override
    public String getScheduleDescription()
    {
        return "Daily at 8:00 AM";
    }

    @Override
    public String getCronString()
    {
        return "0 0 8 * * ?";
    }

    @Override
    public String getDescription()
    {
        return "Daily notification of animals whose cage no longer meets cage size requirements after an occupant's weight, housing, or cage hold changed in the past day";
    }

    @Override
    public String getEmailSubject(Container c)
    {
        return "Cage Size Alert: " + getDateTimeFormat(c).format(new Date());
    }

    @Override
    public HtmlString getHtmlBody(Container c, User u)
    {
        ActionURL reportURL = new ActionURL("ehr", "animalHistory", c);
        reportURL.setFragment("inputType:none&showReport:0&activeReport:cageReqs");
        Renderable reportLink = P(EmailLinks.link("View cage size requirements for all animals", reportURL));

        Set<String> ids = getIdsToReport(c, u);
        SimpleFilter filter = ids == null ? null : new SimpleFilter(FieldKey.fromString("Id"), ids, CompareType.IN);
        TableSelector ts = new TableSelector(getOutOfSizeTable(c, u), filter, new Sort("sqFtSurplus"));
        if ((ids != null && ids.isEmpty()) || !ts.exists())
            return createHtmlFragment(P(B(NO_ANIMALS_OUT_OF_COMPLIANCE)), reportLink);

        List<Renderable> rows = new ArrayList<>();
        for (Map<String, Object> row : ts.getMapCollection())
        {
            String room = toString(row.get("room"));

            rows.add(NotificationHelper.getStripedRow(rows.size(),
                NotificationHelper.getNotificationGridCell(c, toString(row.get("Id")), null, false, true),
                NotificationHelper.getNotificationRoomGridCell(c, room),
                NotificationHelper.getNotificationCageGridCell(c, room, toString(row.get("cage"))),
                NotificationHelper.getNotificationGridCell(c, toString(row.get("cage_type"))),
                NotificationHelper.getNotificationGridCell(c, row.get("date") == null ? null : NotificationHelper.getFormattedDate(c, (Date) row.get("date"))),
                NotificationHelper.getNotificationGridCell(c, toString(row.get("MostRecentWeight"))),
                NotificationHelper.getNotificationGridCell(c, toString(row.get("DaysSinceWeight"))),
                NotificationHelper.getNotificationGridCell(c, toString(row.get("TotalAnimals"))),
                NotificationHelper.getNotificationGridCell(c, toString(row.get("totalRequiredSqFt"))),
                NotificationHelper.getNotificationGridCell(c, toString(row.get("cageSqFt"))),
                getSurplusCell(c, row.get("sqFtSurplus")),
                NotificationHelper.getNotificationGridCell(c, toString(row.get("maxRequiredHeight"))),
                NotificationHelper.getNotificationGridCell(c, toString(row.get("cageHeight"))),
                getSurplusCell(c, row.get("heightSurplus"))));
        }

        return createHtmlFragment(
            P(B(getIntro())),
            TABLE(PRESENTATION_TABLE,
                NotificationHelper.getHeaderRow(c, "Id", "Room", "Location", "Cage Type", "In Date", "Current Weight (kg)", "Days Since Weight",
                        "Total Animals", "Total Required Area (sq ft)*", "Cage Area (sq ft)", "Area Surplus (sq ft)*",
                        "Required Height (in)**", "Cage Height (in)", "Height Surplus (in)**"),
                rows),
            BR(),
            reportLink,
            P(at(style, "font-size:x-small;"), "* Required area is the sum of each cage occupant's minimum floor area for its weight. Area surplus is the cage type's floor area minus the required area; cages in an active hold share both cages' area. Infants under 6 months and animals with no recorded weight are not counted."),
            P(at(style, "font-size:x-small;"), "** Required height is the minimum height for the heaviest occupant. Height surplus is the height of a single cage unit minus the required height, so cages with vertical access may be flagged while still providing adequate space."));
    }

    protected String getIntro()
    {
        return "Below is a list of animals whose cage does not meet cage size requirements and had an occupant with weight, housing, or cage hold changes in the past 24 hours.";
    }

    /** @return the animals to check, or null to report every animal out of compliance */
    protected @Nullable Set<String> getIdsToReport(Container c, User u)
    {
        Set<String> changedIds = new HashSet<>();
        Date since = new Date(System.currentTimeMillis() - TimeUnit.DAYS.toMillis(1));
        SimpleFilter filter = new SimpleFilter(FieldKey.fromString("modified"), since, CompareType.GTE);
        for (String dataset : new String[]{"weight", "housing"})
        {
            TableInfo ti = getStudySchema(c, u).getTable(dataset);
            if (ti != null)
                changedIds.addAll(new TableSelector(ti, PageFlowUtil.set("Id"), filter, null).getArrayList(String.class));
        }
        changedIds.addAll(getIdsInCagesWithRecentHoldChanges(c, u, since));
        if (changedIds.isEmpty())
            return changedIds;

        // Compliance is per cage, so a change to one occupant can put its unchanged cagemates out of compliance too.
        Collection<Map<String, Object>> outOfSize = new TableSelector(getOutOfSizeTable(c, u), PageFlowUtil.set("Id", "cage"), null, null).getMapCollection();
        Set<Object> changedCages = outOfSize.stream()
                .filter(row -> changedIds.contains(toString(row.get("Id"))))
                .map(row -> row.get("cage"))
                .collect(Collectors.toSet());
        return outOfSize.stream()
                .filter(row -> changedCages.contains(row.get("cage")))
                .map(row -> toString(row.get("Id")))
                .collect(Collectors.toSet());
    }

    private TableInfo getOutOfSizeTable(Container c, User u)
    {
        TableInfo ti = getStudySchema(c, u).getTable(OUT_OF_SIZE_QUERY);
        if (ti == null)
            throw new IllegalStateException("Expected '" + OUT_OF_SIZE_QUERY + "' query for the cage size notification");
        return ti;
    }

    // Starting or ending a hold changes the space of everyone in either cage without touching their own records.
    private Set<String> getIdsInCagesWithRecentHoldChanges(Container c, User u, Date since)
    {
        UserSchema nbri = QueryService.get().getUserSchema(u, c, NBRI_EHRSchema.NAME);
        TableInfo holds = nbri == null ? null : nbri.getTable("cageHolds");
        TableInfo housing = getStudySchema(c, u).getTable("housing");
        if (holds == null || housing == null)
            return Set.of();

        // A hold saved in advance takes effect on its start or end date, not when it was saved.
        Date now = new Date();
        SimpleFilter changed = new SimpleFilter();
        changed.addClause(new SimpleFilter.OrClause(
                CompareType.GTE.createFilterClause(FieldKey.fromString("modified"), since),
                new SimpleFilter.AndClause(
                        CompareType.GTE.createFilterClause(FieldKey.fromString("date"), since),
                        CompareType.LTE.createFilterClause(FieldKey.fromString("date"), now)),
                new SimpleFilter.AndClause(
                        CompareType.GTE.createFilterClause(FieldKey.fromString("enddate"), since),
                        CompareType.LTE.createFilterClause(FieldKey.fromString("enddate"), now))));

        Set<String> cages = new HashSet<>();
        new TableSelector(holds, PageFlowUtil.set("primaryCage", "holdCage"), changed, null).forEachMap(row -> {
            cages.add((String) row.get("primaryCage"));
            cages.add((String) row.get("holdCage"));
        });
        if (cages.isEmpty())
            return Set.of();

        SimpleFilter housed = new SimpleFilter(FieldKey.fromString("isActive"), true);
        housed.addCondition(FieldKey.fromString("cage"), cages, CompareType.IN);
        return new HashSet<>(new TableSelector(housing, PageFlowUtil.set("Id"), housed, null).getArrayList(String.class));
    }

    private static Renderable getSurplusCell(Container c, Object surplus)
    {
        boolean deficit = surplus instanceof Number n && n.doubleValue() < 0;
        return NotificationHelper.getNotificationGridCell(c, toString(surplus), deficit ? HIGHLIGHT_STYLE : null, false, false);
    }

    private static @Nullable String toString(@Nullable Object value)
    {
        return value == null ? null : value.toString();
    }
}
