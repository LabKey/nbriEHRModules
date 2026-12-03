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
package org.labkey.nbri_ehr.history;

import org.labkey.api.data.Results;
import org.labkey.api.ehr.history.HematologyLabworkType;
import org.labkey.api.ehr.table.LabResultsPivotCustomizer;
import org.labkey.api.module.Module;
import org.labkey.api.query.FieldKey;
import org.labkey.api.util.PageFlowUtil;

import java.sql.SQLException;

public class NBRIHematologyLabworkType extends HematologyLabworkType
{
    public NBRIHematologyLabworkType(Module module)
    {
        super(module);
    }

    @Override
    protected String getLine(Results rs, boolean redacted) throws SQLException
    {
        StringBuilder sb = new StringBuilder();
        String testId = getTestId(rs);
        Double result = _resultField == null ?  null : rs.getDouble(FieldKey.fromString(_resultField));
        if (rs.wasNull())
        {
            result = null;
        }
        String units = _unitsField == null ?  null : rs.getString(FieldKey.fromString(_unitsField));
        String qualResult = _qualResultField == null ?  null : rs.getString(FieldKey.fromString(_qualResultField));

        if (result != null || qualResult != null)
        {
            sb.append("<td style='padding: 2px;'>").append(PageFlowUtil.filter(testId)).append(": ").append("</td>");
            sb.append("<td style='padding: 2px;'>");

            boolean unitsAppended = false;
            if (result != null)
            {
                sb.append(PageFlowUtil.filter(result));
                if (units != null)
                {
                    sb.append(" ").append(PageFlowUtil.filter(units));
                    unitsAppended = true;
                }
            }

            if (qualResult != null)
            {
                if (result != null)
                    sb.append(", ");

                sb.append(PageFlowUtil.filter(qualResult));

                if (units != null && !unitsAppended)
                    sb.append(" ").append(PageFlowUtil.filter(units));
            }

            sb.append("</td>");

            //append normals
            String normalRange = _normalRangeField == null ?  null : rs.getString(FieldKey.fromString(_normalRangeField));
            String status = _normalRangeStatusField == null ?  "No Range Defined" : rs.getString(FieldKey.fromString(_normalRangeStatusField));
            String color = "";
            if (normalRange != null)
            {
                if (status != null)
                {
                    if (status.equals("High"))
                        color = "#" + LabResultsPivotCustomizer.DEFAULT_HIGH_COLOR;
                    else if (status.equals("Low"))
                        color = "#" + LabResultsPivotCustomizer.DEFAULT_LOW_COLOR;
                }
                sb.append("<td style='padding: 2px;background-color: ").append(color).append(";'>&nbsp;").append(PageFlowUtil.filter(status)).append("&nbsp;</td>");
            }
            else
            {
                if (status == null)
                {
                    color = "#" + LabResultsPivotCustomizer.DEFAULT_NO_RANGE_COLOR;
                    sb.append("<td style='padding: 2px;background-color: ").append(color).append(";'>No Range Defined</td>");
                }
            }
            sb.append("<td style='padding: 2px;'>");
            if (normalRange != null)
            {
                sb.append(" (").append(PageFlowUtil.filter(normalRange)).append(")");
            }
            sb.append("</td>");
        }

        return sb.toString();
    }
}
