/*******************************************************************************
 * Copyright (c) 2015-2016 Oak Ridge National Laboratory.
 * All rights reserved. This program and the accompanying materials
 * are made available under the terms of the Eclipse Public License v1.0
 * which accompanies this distribution, and is available at
 * http://www.eclipse.org/legal/epl-v10.html
 *******************************************************************************/
package org.csstudio.display.builder.model.persist;

/** Common widget model XML tags
 *  @author Kay Kasemir
 *  @author Claudio Rosati
 */
@SuppressWarnings({ "javadoc", "nls" })
public interface XMLTags
{
    /** XML Tag */
    public static final String ACTION = "action",
                               ALPHA = "alpha",
                               BLUE = "blue",
                               CHECK_CONNECTIONS = "check_connections",
                               COLOR = "color",
                               COMMAND = "command",
                               DESCRIPTION = "description",
                               DISPLAY = "display",
                               EXECUTE_AS_ONE = "execute_as_one",
                               FILE = "file",
                               FONT = "font",
                               GREEN = "green",
                               HEIGHT = "height",
                               INHERIT_PARENT_MACROS="inherit_parent_macros",
                               MACROS = "macros",
                               NAME = "name",
                               PATH = "path",
                               PV_NAME = "pv_name",
                               RED = "red",
                               RULE = "rule",
                               SCRIPT = "script",
                               TARGET = "target",
                               TEXT = "text",
                               TIME_FRAME = "timeframe",
                               TRIGGER = "trigger",
                               TYPE = "type",
                               URL = "url",
                               USE_CLASS = "use_class",
                               VALUE = "value",
                               VERSION = "version",
                               WIDGET = "widget",
                               WIDTH = "width",
                               X = "x",
                               Y = "y";
}
