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
import org.labkey.api.ldk.notification.EmailLinks;
import org.labkey.api.module.Module;
import org.labkey.api.query.QueryService;
import org.labkey.api.query.UserSchema;
import org.labkey.api.security.User;
import org.labkey.api.util.DOM.Renderable;
import org.labkey.api.util.HtmlString;
import org.labkey.api.view.ActionURL;

import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Objects;
import java.util.Set;

import static org.labkey.api.util.DOM.Attribute.style;
import static org.labkey.api.util.DOM.BR;
import static org.labkey.api.util.DOM.H4;
import static org.labkey.api.util.DOM.HTML;
import static org.labkey.api.util.DOM.TABLE;
import static org.labkey.api.util.DOM.at;
import static org.labkey.api.util.DOM.createHtml;

public class NBRIProtocolExpirationNotification extends AbstractEHRNotification
{
    public static final int DAYS_AHEAD = 30;

    public NBRIProtocolExpirationNotification(Module owner)
    {
        super(owner);
    }

    @Override
    public String getName()
    {
        return "Protocol Expiration Notification";
    }

    @Override
    public String getScheduleDescription()
    {
        return "Daily at 7:00 AM";
    }

    @Override
    public String getCronString()
    {
        return "0 0 7 * * ?";
    }

    @Override
    public @Nullable HtmlString getHtmlBody(Container c, User u)
    {
        List<ExpiringProtocol> expiringProtocols = getExpiringProtocols(c, u);

        return createHtml(HTML(
            H4(expiringProtocols.isEmpty() ? "No protocols" : "Protocols", " expiring in the next ", DAYS_AHEAD, " days"),
            expiringProtocols.isEmpty() ? null : getTable(c, expiringProtocols),
            BR(),
            EmailLinks.link("All Active Protocols", getExecuteQueryUrl(c, "ehr", "protocol", "Active Protocols"))));
    }

    private Renderable getTable(Container c, List<ExpiringProtocol> expiringProtocols)
    {
        List<Renderable> rows = new ArrayList<>();

        for (int i = 0; i < expiringProtocols.size(); i++)
        {
            ExpiringProtocol protocol = expiringProtocols.get(i);
            rows.add(NotificationHelper.getStripedRow(i,
                NotificationHelper.getNotificationGridCell(getProtocolLink(c, protocol)),
                NotificationHelper.getNotificationGridCell(c, protocol.getTitle()),
                NotificationHelper.getNotificationGridCell(c, protocol.getPi()),
                NotificationHelper.getNotificationGridCell(c, NotificationHelper.getFormattedDate(c, protocol.getExpirationDate())),
                NotificationHelper.getNotificationGridCell(c, String.valueOf(protocol.getDaysUntilExpiration())),
                NotificationHelper.getNotificationGridCell(c, String.valueOf(protocol.getActiveAnimals()))));
        }

        return TABLE(at(style, "border-collapse: collapse;"),
            NotificationHelper.getHeaderRow(c, "Protocol", "Title", "PI", "Expiration Date", "Days Until Expiration", "Active Animals"),
            rows);
    }

    private HtmlString getProtocolLink(Container c, ExpiringProtocol protocol)
    {
        ActionURL url = new ActionURL("ehr", "protocolDetails", c).addParameter("protocol", protocol.getProtocol());
        return EmailLinks.link(Objects.toString(protocol.getDisplayName(), ""), url);
    }

    private List<ExpiringProtocol> getExpiringProtocols(Container c, User u) throws IllegalStateException
    {
        UserSchema userSchema = QueryService.get().getUserSchema(u, c, "ehr");
        TableInfo tableInfo = userSchema.getTable("protocolExpirationNotification", null);

        if (null == tableInfo)
        {
            throw new IllegalStateException("Expected 'protocolExpirationNotification' query for the 'Protocol Expiration' notification");
        }

        TableSelector tableSelector = new TableSelector(tableInfo, Set.of("protocol", "displayName", "title", "pi", "expirationDate", "daysUntilExpiration", "activeAnimals"),
                null, new Sort("expirationDate,protocol"));
        return tableSelector.getArrayList(ExpiringProtocol.class);
    }

    @Override
    public String getDescription()
    {
        return "Daily notification listing protocols that expire within the next " + DAYS_AHEAD + " days";
    }

    @Override
    public String getEmailSubject(Container c)
    {
        return "Protocols expiring in the next " + DAYS_AHEAD + " days";
    }

    public static class ExpiringProtocol
    {
        private String _protocol;
        private String _displayName;
        private String _title;
        private String _pi;
        private Date _expirationDate;
        private int _daysUntilExpiration;
        private int _activeAnimals;

        public String getProtocol()
        {
            return _protocol;
        }

        public void setProtocol(String protocol)
        {
            _protocol = protocol;
        }

        public String getDisplayName()
        {
            return _displayName;
        }

        public void setDisplayName(String displayName)
        {
            _displayName = displayName;
        }

        public String getTitle()
        {
            return _title;
        }

        public void setTitle(String title)
        {
            _title = title;
        }

        public String getPi()
        {
            return _pi;
        }

        public void setPi(String pi)
        {
            _pi = pi;
        }

        public Date getExpirationDate()
        {
            return _expirationDate;
        }

        public void setExpirationDate(Date expirationDate)
        {
            _expirationDate = expirationDate;
        }

        public int getDaysUntilExpiration()
        {
            return _daysUntilExpiration;
        }

        public void setDaysUntilExpiration(int daysUntilExpiration)
        {
            _daysUntilExpiration = daysUntilExpiration;
        }

        public int getActiveAnimals()
        {
            return _activeAnimals;
        }

        public void setActiveAnimals(int activeAnimals)
        {
            _activeAnimals = activeAnimals;
        }
    }
}
