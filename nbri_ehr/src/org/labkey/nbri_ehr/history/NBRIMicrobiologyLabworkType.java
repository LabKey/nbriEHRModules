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
import org.labkey.api.ehr.history.DefaultLabworkType;
import org.labkey.api.module.Module;
import org.labkey.api.query.FieldKey;
import org.labkey.api.util.PageFlowUtil;

import java.sql.SQLException;

public class NBRIMicrobiologyLabworkType extends DefaultLabworkType
{
    protected String _tissueField;

    public NBRIMicrobiologyLabworkType(Module module)
    {
        super("Microbiology", "study", "Microbiology Results", module);
        _qualResultField = "quantity";
        _testIdField = "organism";
        _tissueField = "tissue";
    }

    @Override
    protected String getLine(Results rs, boolean redacted) throws SQLException
    {
        StringBuilder sb = new StringBuilder();

        String result = rs.getString(FieldKey.fromString(_resultField));
        String organism = rs.getString(FieldKey.fromString(_testIdField));

        if (organism != null)
        {
            sb.append("<td style='padding: 2px 5px 2px 0px;'>").append(PageFlowUtil.filter(organism)).append(": ").append("</td>");
            if ("Positive".equalsIgnoreCase(result))
            {
                sb.append("<td style='padding: 2px;background-color: #FF7377;'>").append(PageFlowUtil.filter(result)).append("</td>");
            }
            else
            {
                sb.append("<td style='padding: 2px;'>").append(PageFlowUtil.filter(result)).append("</td>");
            }
        }

        return sb.toString();
    }
}

