package org.csstudio.display.converter.edm;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.stream.Collectors;

import org.csstudio.display.actions.WritePVAction;
import org.csstudio.display.builder.model.persist.ModelWriter;
import org.csstudio.display.builder.model.widgets.ActionButtonWidget;
import org.csstudio.opibuilder.converter.model.EdmModel;
import org.junit.jupiter.api.Test;

@SuppressWarnings("nls")
class MessageButtonTest extends TestHelper
{
    @Test
    void preservesWritePVsWhenButtonsAreMerged() throws Exception
    {
        EdmModel.reloadEdmColorFile("colors.list", getClass().getResourceAsStream("/colors.list"));
        final File edl = new File(getClass().getResource("/message_buttons.edl").toURI());
        final EdmConverter converter = new EdmConverter(edl, null);
        final var children = converter.getDisplayModel().getChildren();
        assertEquals(2, children.size());

        final ActionButtonWidget merged = (ActionButtonWidget) children.get(0);
        final Map<String, WritePVAction> actions = merged.propActions().getValue().getActions().stream()
                .map(action -> (WritePVAction) action)
                .collect(Collectors.toMap(WritePVAction::getDescription, action -> action));
        assertEquals(2, actions.size());
        assertEquals("$(P)$(R)Abort_CMD", actions.get("Abort").getPV());
        assertEquals("1", actions.get("Abort").getValue());
        assertEquals("$(P)$(R)START_CMD", actions.get("Start").getPV());
        assertEquals("2", actions.get("Start").getValue());

        final ActionButtonWidget separate = (ActionButtonWidget) children.get(1);
        final WritePVAction other = (WritePVAction) separate.propActions().getValue().getActions().get(0);
        assertEquals("$(P)OTHER", other.getPV());
        assertEquals("3", other.getValue());
        assertEquals("$(P)OTHER", separate.propPVName().getValue());

        final ByteArrayOutputStream output = new ByteArrayOutputStream();
        final ModelWriter writer = new ModelWriter(output);
        writer.writeModel(converter.getDisplayModel());
        writer.close();
        final String xml = output.toString(StandardCharsets.UTF_8);
        assertTrue(xml.contains("<pv_name>$(P)$(R)Abort_CMD</pv_name>"));
        assertTrue(xml.contains("<pv_name>$(P)$(R)START_CMD</pv_name>"));
    }
}
