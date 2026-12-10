package org.csstudio.display.converter.medm;

import org.csstudio.display.actions.ExecuteCommandAction;
import org.csstudio.display.actions.WritePVAction;
import org.csstudio.display.builder.model.DisplayModel;
import org.csstudio.display.builder.model.Widget;
import org.csstudio.display.builder.model.persist.ModelReader;
import org.csstudio.display.builder.model.properties.ScriptPV;
import org.csstudio.display.builder.model.rules.RuleInfo;
import org.csstudio.display.builder.model.rules.RuleInfo.ExpressionInfo;
import org.csstudio.display.builder.model.widgets.ActionButtonWidget;
import org.csstudio.display.builder.model.widgets.BoolButtonWidget;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileReader;
import java.util.List;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;


@SuppressWarnings("nls")
public class ConverterTest
{
    @BeforeAll
    public static void init()
    {
        final Logger root = Logger.getLogger("");
        root.setLevel(Level.ALL);
        for (Handler handler : root.getHandlers())
            handler.setLevel(root.getLevel());
    }

    @Test
    public void testConverter() throws Exception
    {
        // Convert into tmp file
        final String filename = ConverterTest.class.getResource("/Main_XXXX.adl").getFile();
        if (filename.isEmpty())
            throw new Exception("Cannot obtain test file");

        final File output = File.createTempFile("Main_XXX", ".bob");
        output.deleteOnExit();
        new Converter(new File(filename), output);

        // Dump the resulting *.bob file
        final BufferedReader dump = new BufferedReader(new FileReader(output));
        dump.lines().forEach(System.out::println);
        dump.close();

        // Read into model
        final ModelReader reader = new ModelReader(new FileInputStream(output));
        final DisplayModel model = reader.readModel();

        // Perform some tests
        testCalcRule(model);
    }

    @Test
    public void testConvertedActions() throws Exception
    {
        final File input = new File(ConverterTest.class.getResource("/Actions.adl").toURI());
        final File output = File.createTempFile("Actions", ".bob");
        output.deleteOnExit();
        new Converter(input, output);

        final DisplayModel model = new ModelReader(new FileInputStream(output)).readModel();
        final List<Widget> widgets = model.runtimeChildren().getValue();
        assertEquals(3, widgets.size());

        final ActionButtonWidget message = assertInstanceOf(ActionButtonWidget.class, widgets.get(0));
        assertEquals("Start", message.propText().getValue());
        assertEquals(1, message.propActions().getValue().getActions().size());
        final WritePVAction write = assertInstanceOf(WritePVAction.class,
                message.propActions().getValue().getActions().get(0));
        assertEquals("$(P)$(R)Acquire", write.getPV());
        assertEquals("1", write.getValue());

        final ActionButtonWidget shell = assertInstanceOf(ActionButtonWidget.class, widgets.get(1));
        assertEquals("Commands", shell.propText().getValue());
        assertEquals(2, shell.propActions().getValue().getActions().size());
        final ExecuteCommandAction first = assertInstanceOf(ExecuteCommandAction.class,
                shell.propActions().getValue().getActions().get(0));
        assertEquals("\"First\"", first.getDescription());
        assertEquals("\"echo\" \"first\"", first.getCommand());
        final ExecuteCommandAction second = assertInstanceOf(ExecuteCommandAction.class,
                shell.propActions().getValue().getActions().get(1));
        assertEquals("\"Second\"", second.getDescription());
        assertEquals("\"echo\" \"second\"", second.getCommand());

        final BoolButtonWidget push = assertInstanceOf(BoolButtonWidget.class, widgets.get(2));
        assertEquals(BoolButtonWidget.Mode.PUSH, push.propMode().getValue());
    }

    private void testCalcRule(final DisplayModel model)
    {
        for (Widget widget : model.runtimeChildren().getValue())
        {
            if (! widget.getName().equals("composite #351"))
                continue;

            final List<RuleInfo> rules = widget.propRules().getValue();
            System.out.println(rules);
            assertEquals(rules.size(), 1);

            assertEquals("visible", rules.get(0).getPropID());

            final List<String> pvs = rules.get(0)
                                          .getPVs()
                                          .stream()
                                          .map(ScriptPV::getName)
                                          .collect(Collectors.toList());
            assertEquals(List.of("$(xx):A_SHUTTER_CLOSEDBI", "$(xx):A_BEAM_PRESENTBI", "$(xx):B_SHUTTER_CLOSEDBI", "$(xx):B_BEAM_PRESENTBI"),
                         pvs);

            // Bug used to turn "A&&B&&C&&D" into "pv0&&pv1&&pv2&&", dropping "...pv3"
            final List<ExpressionInfo<?>> expressions = rules.get(0).getExpressions();
            assertEquals(expressions.size(), 1);
            assertEquals("!(pv0&&pv1&&pv2&&pv3)", expressions.get(0).getBoolExp());
        }
    }
}
