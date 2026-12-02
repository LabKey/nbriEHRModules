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
import org.labkey.api.data.Container;
import org.labkey.api.data.Sort;
import org.labkey.api.data.TableInfo;
import org.labkey.api.data.TableSelector;
import org.labkey.api.ehr.notification.AbstractEHRNotification;
import org.labkey.api.module.Module;
import org.labkey.api.query.QueryService;
import org.labkey.api.query.UserSchema;
import org.labkey.api.security.User;
import org.labkey.api.settings.AppProps;
import org.labkey.api.util.PageFlowUtil;

import java.util.List;
import java.util.Set;

public class NBRIDataValidationNotification extends AbstractEHRNotification
{
    private static final String QUERY_NAME = "dataValidationNotification";
    private static final String VIOLATION_STYLE = "background-color: #f8d7da;";

    public NBRIDataValidationNotification(Module owner)
    {
        super(owner);
    }

    @Override
    public String getName()
    {
        return "Data Validation Notification";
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
        return "Daily notification listing alive animals without exactly one active protocol assignment, project assignment, and housing location";
    }

    @Override
    public String getEmailSubject(Container c)
    {
        return "Data Validation Notification";
    }

    @Override
    public @Nullable String getMessageBodyHTML(Container c, User u)
    {
        List<AnimalIssue> issues = getIssues(c, u);
        StringBuilder html = new StringBuilder();
        html.append("<html>");

        if (issues.isEmpty())
        {
            html.append("<h4>No Data Validation Issues</h4>");
        }
        else
        {
            html.append("<h4>Alive animals without exactly one active protocol assignment, project assignment, and housing location</h4>");
            appendTableHtml(c, html, issues);
        }

        String reportUrl = AppProps.getInstance().getBaseServerUrl() + AppProps.getInstance().getContextPath() + c.getPath() +
                "/query-executeQuery.view?schemaName=study&query.queryName=" + QUERY_NAME;
        html.append("<br/><a href=\"").append(PageFlowUtil.filter(reportUrl)).append("\">View Data Validation Issues</a>");

        html.append("</html>");
        return html.toString();
    }

    private void appendTableHtml(Container c, StringBuilder html, List<AnimalIssue> issues)
    {
        html.append("<table style=\"border-collapse: collapse;\">");
        html.append("<tr>");
        html.append(NotificationHelper.getNotificationGridCellHeader(c, "Id"));
        html.append(NotificationHelper.getNotificationGridCellHeader(c, "Species"));
        html.append(NotificationHelper.getNotificationGridCellHeader(c, "Active Protocols"));
        html.append(NotificationHelper.getNotificationGridCellHeader(c, "Active Projects"));
        html.append(NotificationHelper.getNotificationGridCellHeader(c, "Housing Locations"));
        html.append("</tr>");

        for (int i = 0; i < issues.size(); i++)
        {
            AnimalIssue issue = issues.get(i);
            String bgColor = i % 2 == 0 ? "#f2f2f2" : "#fff";
            html.append("<tr style=\"background-color:").append(bgColor).append("\">");

            html.append(NotificationHelper.getNotificationGridCell(c, issue.getId(), null, false, true, false));
            html.append(NotificationHelper.getNotificationGridCell(c, issue.getSpecies()));
            html.append(getCountCell(c, issue.getProtocolCount(), issue.getProtocols()));
            html.append(getCountCell(c, issue.getProjectCount(), issue.getProjects()));
            html.append(getCountCell(c, issue.getHousingCount(), issue.getLocations()));
            html.append("</tr>");
        }

        html.append("</table>");
    }

    private String getCountCell(Container c, int count, @Nullable String values)
    {
        String text = count == 0 ? "None" : values;
        return NotificationHelper.getNotificationGridCell(c, text, count == 1 ? null : VIOLATION_STYLE, false, false, false);
    }

    private List<AnimalIssue> getIssues(Container c, User u) throws IllegalStateException
    {
        UserSchema userSchema = QueryService.get().getUserSchema(u, c, "study");
        TableInfo tableInfo = userSchema.getTable(QUERY_NAME, null);

        if (null == tableInfo)
        {
            throw new IllegalStateException("Expected '" + QUERY_NAME + "' query for the 'Data Validation' notification");
        }

        TableSelector tableSelector = new TableSelector(tableInfo,
                Set.of("Id", "species", "protocolCount", "protocols", "projectCount", "projects", "housingCount", "locations"),
                null, new Sort("Id"));
        return tableSelector.getArrayList(AnimalIssue.class);
    }

    public static class AnimalIssue
    {
        private String _id;
        private String _species;
        private int _protocolCount;
        private String _protocols;
        private int _projectCount;
        private String _projects;
        private int _housingCount;
        private String _locations;

        public String getId()
        {
            return _id;
        }

        public void setId(String id)
        {
            _id = id;
        }

        public String getSpecies()
        {
            return _species;
        }

        public void setSpecies(String species)
        {
            _species = species;
        }

        public int getProtocolCount()
        {
            return _protocolCount;
        }

        public void setProtocolCount(int protocolCount)
        {
            _protocolCount = protocolCount;
        }

        public String getProtocols()
        {
            return _protocols;
        }

        public void setProtocols(String protocols)
        {
            _protocols = protocols;
        }

        public int getProjectCount()
        {
            return _projectCount;
        }

        public void setProjectCount(int projectCount)
        {
            _projectCount = projectCount;
        }

        public String getProjects()
        {
            return _projects;
        }

        public void setProjects(String projects)
        {
            _projects = projects;
        }

        public int getHousingCount()
        {
            return _housingCount;
        }

        public void setHousingCount(int housingCount)
        {
            _housingCount = housingCount;
        }

        public String getLocations()
        {
            return _locations;
        }

        public void setLocations(String locations)
        {
            _locations = locations;
        }
    }
}
