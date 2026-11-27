package org.csstudio.display.actions;

import org.csstudio.display.builder.model.DisplayModel;
import org.csstudio.display.builder.model.Widget;
import org.csstudio.display.builder.model.persist.ModelReader;
import org.csstudio.display.builder.model.persist.ModelWriter;
import org.csstudio.display.builder.model.properties.ActionInfos;
import org.csstudio.display.builder.model.spi.ActionInfo;
import org.csstudio.display.builder.model.widgets.ActionButtonWidget;
import org.junit.jupiter.api.Test;
import org.phoebus.framework.macros.Macros;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.Charset;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * Test the Open Display action
 *
 * @author Becky Auger-Williams
 */
public class OpenDisplayTest {
    @Test
    public void missing_inherit_parent_macro_in_xml() {
        String xml =
                "<display version=\"2.0.0\">" +
                "  <widget type=\"action_button\" version=\"3.0.0\">" +
                "    <name>Action Button</name>" +
                "    <actions>" +
                "      <action type=\"open_display\">" +
                "        <description>Open Display</description>" +
                "        <file>test.bob</file>" +
                "        <target>window</target>" +
                "      </action>" +
                "    </actions>" +
                "    <text>Open window</text>" +
                "    <x>0</x>" +
                "    <y>0</y>" +
                "    <width>100</width>" +
                "    <tooltip>$(actions)</tooltip>" +
                "  </widget>" +
                "</display>";

        InputStream stream = new ByteArrayInputStream(xml.getBytes(Charset.forName("UTF-8")));
        try {
            ModelReader reader = new ModelReader(stream);
            DisplayModel model = reader.readModel();
            assertTrue(model.isClean());

            // Check ActionButton widget
            final List<Widget> widgets = model.getChildren();
            assertTrue(widgets.size() == 1);
            assertInstanceOf(ActionButtonWidget.class, widgets.getFirst());
            ActionButtonWidget actionButton = (ActionButtonWidget) widgets.getFirst();

            // Check actions
            List<ActionInfo> actions = actionButton.propActions().getValue().getActions();
            assertTrue(actions.size() == 1);
            assertInstanceOf(OpenDisplayAction.class, actions.getFirst());

            // Check inherit parent macros prop
            OpenDisplayAction openDisplayAction = (OpenDisplayAction) actions.getFirst();
            assertTrue(openDisplayAction.getInheritParentMacros());
        } catch (Exception e) {
            e.printStackTrace();
            fail("Exception thrown" + e.getLocalizedMessage());
        }
    }

    @Test
    public void inherit_parent_macros_false_xml() {
        String xml =
                "<display version=\"2.0.0\">" +
                "  <widget type=\"action_button\" version=\"3.0.0\">" +
                "    <name>Action Button</name>" +
                "    <actions>" +
                "      <action type=\"open_display\">" +
                "        <description>Open Display</description>" +
                "        <file>test.bob</file>" +
                "        <target>window</target>" +
                "        <inherit_parent_macros>false</inherit_parent_macros>" +
                "      </action>" +
                "    </actions>" +
                "    <text>Open window</text>" +
                "    <x>0</x>" +
                "    <y>0</y>" +
                "    <width>100</width>" +
                "    <tooltip>$(actions)</tooltip>" +
                "  </widget>"+
                "</display>";

        InputStream stream = new ByteArrayInputStream(xml.getBytes(Charset.forName("UTF-8")));
        try {
            ModelReader reader = new ModelReader(stream);
            DisplayModel model = reader.readModel();
            assertTrue(model.isClean());

            // Check ActionButton widget
            final List<Widget> widgets = model.getChildren();
            assertTrue(widgets.size() == 1);
            assertInstanceOf(ActionButtonWidget.class, widgets.getFirst());
            ActionButtonWidget actionButton = (ActionButtonWidget) widgets.getFirst();

            // Check actions on widget
            List<ActionInfo> actions = actionButton.propActions().getValue().getActions();
            assertTrue(actions.size() == 1);
            assertInstanceOf(OpenDisplayAction.class, actions.getFirst());

            // Check inherit parent macros prop
            OpenDisplayAction openDisplayAction = (OpenDisplayAction) actions.getFirst();
            assertFalse(openDisplayAction.getInheritParentMacros());
        } catch (Exception e) {
            e.printStackTrace();
            fail("Exception thrown" + e.getLocalizedMessage());
        }
    }

    @Test
    public void write_inherit_parent_macros_to_xml() {
        ActionButtonWidget button = new ActionButtonWidget();
        Macros macros = new Macros();
        OpenDisplayAction openDisplayAction = new OpenDisplayAction(
                "Open Display",
                "test.bob",
                macros,
                OpenDisplayAction.Target.WINDOW,
                null,
                false);

        ActionInfos actionInfos = new ActionInfos(List.of(openDisplayAction), false);
        button.propActions().setValue(actionInfos);
        try {
            final String xml = ModelWriter.getXML(List.of(button));
            assertTrue(xml.contains("<inherit_parent_macros>false</inherit_parent_macros>"));
        } catch (Exception e) {
            e.printStackTrace();
            fail("Exception thrown" + e.getLocalizedMessage());
        }
    }

    @Test
    public void default_open_display_action_constuctors() {
        OpenDisplayAction openDisplayActionConstruct1 = new OpenDisplayAction();

        assertTrue(openDisplayActionConstruct1.getInheritParentMacros() == true);
        assertTrue(openDisplayActionConstruct1.getTarget() == OpenDisplayAction.Target.REPLACE);

        OpenDisplayAction openDisplayActionConstruct2 = new OpenDisplayAction(
                "Open Display",
                "test.bob",
                new Macros(),
                OpenDisplayAction.Target.WINDOW);

        assertTrue(openDisplayActionConstruct2.getInheritParentMacros() == true);
        assertTrue(openDisplayActionConstruct2.getTarget() == OpenDisplayAction.Target.WINDOW);
    }
}
