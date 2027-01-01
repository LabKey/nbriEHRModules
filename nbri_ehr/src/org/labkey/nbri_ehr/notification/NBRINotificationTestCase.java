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

import org.apache.commons.lang3.time.DateUtils;
import org.jetbrains.annotations.Nullable;
import org.junit.Test;
import org.labkey.api.data.Container;
import org.labkey.api.ldk.notification.Notification;
import org.labkey.api.module.Module;
import org.labkey.api.module.ModuleLoader;
import org.labkey.api.query.QueryDefinition;
import org.labkey.api.query.QueryService;
import org.labkey.api.query.QueryUrls;
import org.labkey.api.query.SchemaKey;
import org.labkey.api.security.permissions.AbstractContainerScopingTest;
import org.labkey.api.settings.AppProps;
import org.labkey.api.settings.LookAndFeelProperties;
import org.labkey.api.study.StudyService;
import org.labkey.api.study.TimepointType;
import org.labkey.api.test.TestTimeout;
import org.labkey.api.util.HtmlString;
import org.labkey.api.util.JunitUtil;
import org.labkey.api.util.PageFlowUtil;
import org.labkey.api.view.ActionURL;
import org.labkey.nbri_ehr.NBRI_EHRModule;

import java.text.SimpleDateFormat;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

/** Saved queries named like the module's own return fixed rows, so no NBRI datasets are needed. */
@TestTimeout(180)
public class NBRINotificationTestCase extends AbstractContainerScopingTest
{
    private static final String ID = "<i>R1</i> & co";
    private static final String ID_2 = "R2";
    private static final String ID_3 = "R3";
    private static final String SPECIES = "<i>Rhesus</i> & 1";
    private static final String ROOM = "<i>Room</i> & 1";
    private static final String CAGE = "<i>Cage</i> & 1";
    private static final String TEXT = "<i>Text</i> & more";

    private static final String CELL_STYLE = "padding: 5px; vertical-align: top; border: 1px solid #000000;";
    private static final String HIGHLIGHT = "background-color:#FF7377";
    private static final String CAGE_SIZE_HEADERS = "Id|Room|Location|Cage Type|In Date|Current Weight (kg)|Days Since Weight|Total Animals|" +
        "Total Required Area (sq ft)*|Cage Area (sq ft)|Area Surplus (sq ft)*|Required Height (in)**|Cage Height (in)|Height Surplus (in)**";
    private static final String CAGE_SIZE_FOOTNOTES =
        "<p style=\"font-size:x-small;\">* Required area is the sum of each cage occupant's minimum floor area for its weight. Area surplus is the cage type's floor area minus the required area; cages in an active hold share both cages' area. Infants under 6 months and animals with no recorded weight are not counted.</p>" +
        "<p style=\"font-size:x-small;\">** Required height is the minimum height for the heaviest occupant. Height surplus is the height of a single cage unit minus the required height, so cages with vertical access may be flagged while still providing adequate space.</p>";

    /** Columns that aren't VARCHAR */
    private static final Map<String, String> TYPES = Map.ofEntries(
        Map.entry("activeAnimals", "INTEGER"),
        Map.entry("date", "TIMESTAMP"),
        Map.entry("daysOverdue", "INTEGER"),
        Map.entry("daysUntilExpiration", "INTEGER"),
        Map.entry("expirationDate", "TIMESTAMP"),
        Map.entry("heightSurplus", "DOUBLE"),
        Map.entry("modified", "TIMESTAMP"),
        Map.entry("sqFtSurplus", "DOUBLE"),
        Map.entry("windowEnd", "TIMESTAMP"),
        Map.entry("windowStart", "TIMESTAMP"));

    private final Module _module = ModuleLoader.getInstance().getModule(NBRI_EHRModule.class);
    private final Date _today = new Date();

    private Container _container;

    private void createStudy(String name)
    {
        _container = createContainer(name, ModuleLoader.getInstance().getModule(StudyService.get().getStudyModuleClass()));
        StudyService.get().createStudy(_container, getAdmin(), "Notifications", TimepointType.CONTINUOUS, true, "Animal", "Animals", "Id");
    }

    private static Object[] row(Object... values)
    {
        return values;
    }

    private static String literal(@Nullable Object value, String type)
    {
        String s = value instanceof Date d ? new SimpleDateFormat("yyyy-MM-dd HH:mm:ss").format(d) : value == null ? null : value.toString();
        return "CAST(" + (s == null ? "NULL" : "'" + s.replace("'", "''") + "'") + " AS " + type + ")";
    }

    /** Create or replace a query that returns {@code rows}, or the columns alone if there are none */
    private void saveQuery(String schema, String name, String columnList, Object[]... rows)
    {
        String[] columns = columnList.split(", ");
        Object[][] selects = rows.length == 0 ? new Object[][]{new Object[columns.length]} : rows;
        String sql = Arrays.stream(selects)
            .map(row -> IntStream.range(0, columns.length)
                .mapToObj(i -> literal(row[i], TYPES.getOrDefault(columns[i], "VARCHAR")) + " AS \"" + columns[i] + "\"")
                .collect(Collectors.joining(", ", "SELECT ", "")))
            .collect(Collectors.joining(" UNION ALL "));
        if (rows.length == 0)
            sql = "SELECT * FROM (" + sql + ") x WHERE 1 = 0";

        QueryDefinition def = QueryService.get().getQueryDef(getAdmin(), _container, schema, name);
        if (def == null)
            def = QueryService.get().createQueryDef(getAdmin(), _container, SchemaKey.fromParts(schema), name);
        def.setSql(sql);
        def.save(getAdmin(), _container);
    }

    /** Removes only differences that don't render, such as the ids links get within a request. It must leave a missing or doubled encoding of &lt; or &amp; visible. */
    private static String normalize(String html)
    {
        return html.replaceAll("<br ?/>", "<br>").replaceAll(" id=\"a_\\d+\"", "").replace("&gt;", ">").replace("&#039;", "'");
    }

    private String date(Date date)
    {
        return new SimpleDateFormat(LookAndFeelProperties.getInstance(_container).getDefaultDateFormat()).format(date);
    }

    private static String link(String text, ActionURL url)
    {
        String href = url.getURIString();
        assertTrue(href, href.startsWith(AppProps.getInstance().getBaseServerUrl() + "/"));
        return "<a href=\"" + PageFlowUtil.filter(href) + "\">" + PageFlowUtil.filter(text) + "</a>";
    }

    private static String htmlCell(String html, String extraStyle)
    {
        return "<td style=\"" + CELL_STYLE + extraStyle + "\">" + html + "</td>";
    }

    private static String cell(@Nullable String value)
    {
        return htmlCell(PageFlowUtil.filter(value), "");
    }

    private static String highlighted(String value)
    {
        return htmlCell(PageFlowUtil.filter(value), HIGHLIGHT);
    }

    private String idCell(String id)
    {
        return htmlCell(link(id, new ActionURL("ehr", "participantView", _container).addParameter("participantId", id)), "");
    }

    private static List<String> cells(String... cells)
    {
        return List.of(cells);
    }

    /** Most of the queries are unsorted, so take the row order from {@code body}. The colors must still alternate. */
    @SafeVarargs
    private static String table(String body, boolean presentation, String headers, List<String>... rows)
    {
        List<String> sorted = Arrays.stream(rows).map(cells -> normalize(String.join("", cells)))
            .sorted(Comparator.comparingInt(body::indexOf)).toList();
        StringBuilder sb = new StringBuilder("<table " + (presentation ? "role=\"presentation\" " : "") + "style=\"border-collapse: collapse;\"><tr>");
        for (String header : headers.split("\\|"))
            sb.append("<th style=\"").append(CELL_STYLE).append("\"><b>").append(header).append("</b></th>");
        sb.append("</tr>");
        for (int i = 0; i < sorted.size(); i++)
            sb.append("<tr style=\"background-color:").append(i % 2 == 0 ? "#f2f2f2" : "#fff").append("\">").append(sorted.get(i)).append("</tr>");
        return sb.append("</table>").toString();
    }

    private void verifyBody(Notification notification, Function<String, String> expected)
    {
        String name = notification.getClass().getSimpleName();
        HtmlString html = notification.getHtmlBody(_container, getAdmin());
        assertNotNull(name, html);
        String body = normalize(html.toString());
        assertEquals(name, normalize(expected.apply(body)), body);
    }

    private String roomCell()
    {
        return htmlCell(link(ROOM, new ActionURL("nbri_ehr", "cageDetails", _container).addParameter("room", ROOM)), "");
    }

    private String cageCell()
    {
        return htmlCell(link(CAGE, new ActionURL("nbri_ehr", "cageDetails", _container).addParameter("room", ROOM).addParameter("cage", CAGE)), "");
    }

    private String cageSizeLink()
    {
        ActionURL url = new ActionURL("ehr", "animalHistory", _container);
        url.setFragment("inputType:none&showReport:0&activeReport:cageReqs");
        return "<p>" + link("View cage size requirements for all animals", url) + "</p>";
    }

    @Test
    public void testCageSize()
    {
        createStudy("CageSize");
        NBRICageSizeNotification daily = new NBRICageSizeNotification(_module);
        NBRICageSizeNotification weekly = new NBRIWeeklyCageSizeNotification(_module);
        String columns = "Id, room, cage, cage_type, date, MostRecentWeight, DaysSinceWeight, TotalAnimals, totalRequiredSqFt, cageSqFt, sqFtSurplus, maxRequiredHeight, cageHeight, heightSurplus";
        saveQuery("study", "weight", "Id, modified");
        saveQuery("study", "housing", "Id, modified");
        saveQuery("study", "cageSizeReqsOOS", columns);
        String noAnimals = "<p><b>No Animals Out of Cage Size Compliance</b></p>" + cageSizeLink();
        verifyBody(daily, _ -> noAnimals);
        verifyBody(weekly, _ -> noAnimals);

        Date moved = DateUtils.addDays(_today, -4);
        saveQuery("study", "cageSizeReqsOOS", columns,
            row(ID, ROOM, CAGE, TEXT, moved, "5.5", "3", "2", "8.6", "4.3", -1.5, "32", "30", -2.5),
            row(ID_2, null, CAGE, null, null, null, null, null, null, null, 0.5, null, null, null),
            row(ID_3, ROOM, null, null, null, null, null, null, null, null, 1.5, null, null, 2.5));
        // No animal has changed
        verifyBody(daily, _ -> noAnimals);

        // The unchanged cagemate is reported too
        saveQuery("study", "weight", "Id, modified", row(ID, _today));
        String empty = cell(null);
        List<String> row1 = cells(idCell(ID), roomCell(), cageCell(), cell(TEXT), cell(date(moved)), cell("5.5"), cell("3"), cell("2"), cell("8.6"), cell("4.3"), highlighted("-1.5"), cell("32"), cell("30"), highlighted("-2.5"));
        List<String> row2 = cells(idCell(ID_2), empty, cell(CAGE), empty, empty, empty, empty, empty, empty, empty, cell("0.5"), empty, empty, empty);
        List<String> row3 = cells(idCell(ID_3), roomCell(), empty, empty, empty, empty, empty, empty, empty, empty, cell("1.5"), empty, empty, cell("2.5"));
        verifyBody(daily, body ->
            "<p><b>Below is a list of animals whose cage does not meet cage size requirements and had an occupant with weight, housing, or cage hold changes in the past 24 hours.</b></p>" +
            table(body, true, CAGE_SIZE_HEADERS, row1, row2) + "<br>" + cageSizeLink() + CAGE_SIZE_FOOTNOTES);
        verifyBody(weekly, body ->
            "<p><b>Below is a list of all animals whose cage does not meet cage size requirements.</b></p>" +
            table(body, true, CAGE_SIZE_HEADERS, row1, row2, row3) + "<br>" + cageSizeLink() + CAGE_SIZE_FOOTNOTES);
    }

    private String procedureLink()
    {
        ActionURL url = PageFlowUtil.urlProvider(QueryUrls.class).urlExecuteQuery(_container, "study", "prcOverdue");
        return "<br>" + link("Click here to view Overdue Procedures report with additional actions.", url) + "</html>";
    }

    @Test
    public void testProcedureOverdue()
    {
        createStudy("Procedures");
        NBRIProcedureOverdueNotification notification = new NBRIProcedureOverdueNotification(_module);
        String columns = "Id, species, room, cage, procedure, orderedBy, windowStart, windowEnd, daysOverdue, remark";
        saveQuery("study", "prcOverdueNotification", columns);
        verifyBody(notification, _ -> "<html><h4>No overdue procedures</h4>" + procedureLink());

        Date start = DateUtils.addDays(_today, -5);
        Date end = DateUtils.addDays(_today, -3);
        saveQuery("study", "prcOverdueNotification", columns,
            row(ID, SPECIES, ROOM, CAGE, TEXT + 1, TEXT + 2, start, end, 3, TEXT + 3),
            row(ID_2, null, null, null, null, null, start, end, 4, null));
        String empty = cell(null);
        verifyBody(notification, body -> "<html><h4>Animals with overdue procedures</h4>" +
            table(body, false, "Id|Species|Room|Cage|Procedure|Ordered By|Window Start|Window End|Days Overdue|Remark",
                cells(idCell(ID), cell(SPECIES), cell(ROOM), cell(CAGE), cell(TEXT + 1), cell(TEXT + 2), cell(date(start)), cell(date(end)), cell("3"), cell(TEXT + 3)),
                cells(idCell(ID_2), empty, empty, empty, empty, empty, cell(date(start)), cell(date(end)), cell("4"), empty)) +
            procedureLink());
    }

    private String protocolCell(String protocol, String text)
    {
        return htmlCell(link(text, new ActionURL("ehr", "protocolDetails", _container).addParameter("protocol", protocol)), "");
    }

    @Test
    public void testProtocolExpiration()
    {
        _container = createContainer("Protocols", ModuleLoader.getInstance().getModule("EHR"));
        NBRIProtocolExpirationNotification notification = new NBRIProtocolExpirationNotification(_module);
        String footer = "<br>" + link("All Active Protocols", PageFlowUtil.urlProvider(QueryUrls.class).urlExecuteQuery(_container, "ehr", "protocol")
            .addParameter("query.viewName", "Active Protocols")) + "</html>";
        String columns = "protocol, displayName, title, pi, expirationDate, daysUntilExpiration, activeAnimals";
        saveQuery("ehr", "protocolExpirationNotification", columns);
        verifyBody(notification, _ -> "<html><h4>No protocols expiring in the next 30 days</h4>" + footer);

        Date expires = DateUtils.addDays(_today, 5);
        Date expiresLater = DateUtils.addDays(_today, 6);
        saveQuery("ehr", "protocolExpirationNotification", columns,
            row("p&1", TEXT + 1, TEXT + 2, TEXT + 3, expires, 5, 12),
            row("p2", null, null, null, expiresLater, 6, 0));
        String empty = cell(null);
        verifyBody(notification, body -> "<html><h4>Protocols expiring in the next 30 days</h4>" +
            table(body, false, "Protocol|Title|PI|Expiration Date|Days Until Expiration|Active Animals",
                cells(protocolCell("p&1", TEXT + 1), cell(TEXT + 2), cell(TEXT + 3), cell(date(expires)), cell("5"), cell("12")),
                cells(protocolCell("p2", ""), empty, empty, cell(date(expiresLater)), cell("6"), cell("0"))) +
            footer);
    }

    @Test
    public void testPlaceholdersSendNothing() throws Exception
    {
        for (Notification n : List.of(new NBRIClinicalMoveNotification(), new NBRIDailyHealthUrgentNotification(), new NBRIDeathNotification(),
            new NBRINecropsyFinalNotification(), new NBRINecropsyPreliminaryNotification(), new NBRINecropsyRequestNotification(), new NBRIPregnancyOutcomeNotification()))
        {
            assertNull(n.getClass().getSimpleName(), n.createMessage(JunitUtil.getTestContainer(), getAdmin()));
        }
    }
}
