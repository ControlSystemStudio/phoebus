/*******************************************************************************
 * Copyright (c) 2018-2022 Oak Ridge National Laboratory.
 * All rights reserved. This program and the accompanying materials
 * are made available under the terms of the Eclipse Public License v1.0
 * which accompanies this distribution, and is available at
 * http://www.eclipse.org/legal/epl-v10.html
 *******************************************************************************/
package org.phoebus.applications.alarm.ui;

import java.util.Arrays;
import java.util.logging.Logger;

import org.phoebus.applications.alarm.client.AlarmClient;
import org.phoebus.applications.alarm.client.AlarmClientState;
import org.phoebus.applications.alarm.model.SeverityLevel;
import org.phoebus.security.authorization.AuthorizationService;
import org.phoebus.ui.Preferences;
import org.phoebus.ui.javafx.ImageCache;

import javafx.geometry.Insets;
import javafx.scene.control.Label;
import javafx.scene.image.Image;
import javafx.scene.layout.Background;
import javafx.scene.layout.BackgroundFill;
import javafx.scene.layout.CornerRadii;
import javafx.scene.paint.Color;

/** Common alarm UI helpers
 *
 *  <p>Icons for {@link SeverityLevel}.
 *
 *  @author Tanvi Ashwarya
 *  @author Kay Kasemir
 */
@SuppressWarnings("nls")
public class AlarmUI
{
    private static final Logger LOGGER = Logger.getLogger(AlarmUI.class.getName());

    /** Factor used to adjust color brightness or saturation */
    private static final double ADJUST = 0.5;

    // Next arrays follow the ordinal of SeverityLevel
    private static final Color[] severity_colors = new Color[]
    {
        createColor(Preferences.ok_severity_text_color),                                         // OK
        createColor(Preferences.minor_severity_text_color)    .deriveColor(0, 1.0, ADJUST, 1.0), // MINOR_ACK
        createColor(Preferences.major_severity_text_color)    .deriveColor(0, 1.0, ADJUST, 1.0), // MAJOR_ACK
        createColor(Preferences.invalid_severity_text_color)  .deriveColor(0, 1.0, ADJUST, 1.0), // INVALID_ACK
        createColor(Preferences.undefined_severity_text_color).deriveColor(0, 1.0, ADJUST, 1.0), // UNDEFINED_ACK
        createColor(Preferences.minor_severity_text_color),                                      // MINOR
        createColor(Preferences.major_severity_text_color),                                      // MAJOR
        createColor(Preferences.invalid_severity_text_color),                                    // INVALID
        createColor(Preferences.undefined_severity_text_color)                                   // UNDEFINED
    };

    private static final Color[] alarm_area_panel_severity_colors = new Color[]
            {
                    createColor(Preferences.alarm_area_panel_ok_severity_text_color),                                         // OK
                    createColor(Preferences.alarm_area_panel_minor_severity_text_color)    .deriveColor(0, 1.0, ADJUST, 1.0), // MINOR_ACK
                    createColor(Preferences.alarm_area_panel_major_severity_text_color)    .deriveColor(0, 1.0, ADJUST, 1.0), // MAJOR_ACK
                    createColor(Preferences.alarm_area_panel_invalid_severity_text_color)  .deriveColor(0, 1.0, ADJUST, 1.0), // INVALID_ACK
                    createColor(Preferences.alarm_area_panel_undefined_severity_text_color).deriveColor(0, 1.0, ADJUST, 1.0), // UNDEFINED_ACK
                    createColor(Preferences.alarm_area_panel_minor_severity_text_color),                                      // MINOR
                    createColor(Preferences.alarm_area_panel_major_severity_text_color),                                      // MAJOR
                    createColor(Preferences.alarm_area_panel_invalid_severity_text_color),                                    // INVALID
                    createColor(Preferences.alarm_area_panel_undefined_severity_text_color)                                   // UNDEFINED
            };

    private static Color createColor(int[] rgb)
    {
        if (rgb.length == 3)
            return Color.rgb(rgb[0], rgb[1], rgb[2]);
        else if (rgb.length == 4)
            return Color.rgb(rgb[0], rgb[1], rgb[2], rgb[3]/255.0);
        LOGGER.severe("Expecting R,G,B or R,G,B,A, got " + Arrays.toString(rgb));
        return Color.RED;
    }

    private static final Image[] severity_icons = new Image[]
    {
        null, // OK
        ImageCache.getImage(AlarmUI.class, "/icons/minor_ack.png"),
        ImageCache.getImage(AlarmUI.class, "/icons/major_ack.png"),
        ImageCache.getImage(AlarmUI.class, "/icons/undefined_ack.png"),
        ImageCache.getImage(AlarmUI.class, "/icons/undefined_ack.png"),
        ImageCache.getImage(AlarmUI.class, "/icons/minor.png"),
        ImageCache.getImage(AlarmUI.class, "/icons/major.png"),
        ImageCache.getImage(AlarmUI.class, "/icons/undefined.png"),
        ImageCache.getImage(AlarmUI.class, "/icons/undefined.png")
    };

    private static final Background[] severity_backgrounds = new Background[]
    {
        new Background(new BackgroundFill(createColor(Preferences.ok_severity_background_color), CornerRadii.EMPTY, Insets.EMPTY)), // OK
        new Background(new BackgroundFill(createColor(Preferences.minor_severity_background_color).deriveColor(0, ADJUST, 1.0, 1.0), CornerRadii.EMPTY, Insets.EMPTY)), // MINOR_ACK
        new Background(new BackgroundFill(createColor(Preferences.major_severity_background_color).deriveColor(0, ADJUST, 1.0, 1.0), CornerRadii.EMPTY, Insets.EMPTY)), // MAJOR_ACK
        new Background(new BackgroundFill(createColor(Preferences.invalid_severity_background_color).deriveColor(0, ADJUST, 1.0, 1.0), CornerRadii.EMPTY, Insets.EMPTY)), // INVALID_ACK
        new Background(new BackgroundFill(createColor(Preferences.undefined_severity_background_color).deriveColor(0, ADJUST, 1.0, 1.0), CornerRadii.EMPTY, Insets.EMPTY)), // UNDEFINED_ACK
        new Background(new BackgroundFill(createColor(Preferences.minor_severity_background_color), CornerRadii.EMPTY, Insets.EMPTY)), // MINOR
        new Background(new BackgroundFill(createColor(Preferences.major_severity_background_color), CornerRadii.EMPTY, Insets.EMPTY)), // MAJOR
        new Background(new BackgroundFill(createColor(Preferences.invalid_severity_background_color), CornerRadii.EMPTY, Insets.EMPTY)), // INVALID
        new Background(new BackgroundFill(createColor(Preferences.undefined_severity_background_color), CornerRadii.EMPTY, Insets.EMPTY)), // UNDEFINED
    };

    private static final Color[] severity_background_colors = new Color[]
    {
        createColor(Preferences.ok_severity_background_color),                                                                            // OK
        createColor(Preferences.minor_severity_background_color)    .deriveColor(0, ADJUST, 1.0, 1.0), // MINOR_ACK
        createColor(Preferences.major_severity_background_color)    .deriveColor(0, ADJUST, 1.0, 1.0), // MAJOR_ACK
        createColor(Preferences.invalid_severity_background_color)  .deriveColor(0, ADJUST, 1.0, 1.0), // INVALID_ACK
        createColor(Preferences.undefined_severity_background_color).deriveColor(0, ADJUST, 1.0, 1.0), // UNDEFINED_ACK
        createColor(Preferences.minor_severity_background_color)                                                                        , // MINOR
        createColor(Preferences.major_severity_background_color)                                                                        , // MAJOR
        createColor(Preferences.invalid_severity_background_color)                                                                      , // INVALID
        createColor(Preferences.undefined_severity_background_color)                                                                    , // UNDEFINED
    };

    private static final Color[] alarm_area_panel_severity_backgrounds = new Color[]
    {
        createColor(Preferences.alarm_area_panel_ok_severity_background_color),                                                                            // OK
        createColor(Preferences.alarm_area_panel_minor_severity_background_color)    .deriveColor(0, ADJUST, 1.0, 1.0), // MINOR_ACK
        createColor(Preferences.alarm_area_panel_major_severity_background_color)    .deriveColor(0, ADJUST, 1.0, 1.0), // MAJOR_ACK
        createColor(Preferences.alarm_area_panel_invalid_severity_background_color)  .deriveColor(0, ADJUST, 1.0, 1.0), // INVALID_ACK
        createColor(Preferences.alarm_area_panel_undefined_severity_background_color).deriveColor(0, ADJUST, 1.0, 1.0), // UNDEFINED_ACK
        createColor(Preferences.alarm_area_panel_minor_severity_background_color),                                                                         // MINOR
        createColor(Preferences.alarm_area_panel_major_severity_background_color),                                                                         // MAJOR
        createColor(Preferences.alarm_area_panel_invalid_severity_background_color),                                                                       // INVALID
        createColor(Preferences.alarm_area_panel_undefined_severity_background_color),                                                                     // UNDEFINED
    };

    private static final Color[] legacy_table_severity_backgrounds = new Color[]
    {
        createColor(Preferences.ok_severity_text_color),                                                                         // OK
        createColor(Preferences.minor_severity_text_color)    .deriveColor(0, ADJUST, 1.0, 1.0), // MINOR_ACK
        createColor(Preferences.major_severity_text_color)    .deriveColor(0, ADJUST, 1.0, 1.0), // MAJOR_ACK
        createColor(Preferences.invalid_severity_text_color)  .deriveColor(0, ADJUST, 1.0, 1.0), // INVALID_ACK
        createColor(Preferences.undefined_severity_text_color).deriveColor(0, ADJUST, 1.0, 1.0), // UNDEFINED_ACK
        createColor(Preferences.minor_severity_text_color),                                                                      // MINOR
        createColor(Preferences.major_severity_text_color),                                                                      // MAJOR
        createColor(Preferences.invalid_severity_text_color),                                                                    // INVALID
        createColor(Preferences.undefined_severity_text_color),                                                                  // UNDEFINED
    };

    private static final Color disabled_color = createColor(Preferences.disabled_alarms_text_color);
    private static final Background disabled_background = new Background(new BackgroundFill(createColor(Preferences.disabled_alarms_background_color), CornerRadii.EMPTY, Insets.EMPTY));

    /** Icon for disabled alarms */
    public static final Image disabled_icon = ImageCache.getImage(AlarmUI.class, "/icons/disabled.png");

    /** @param severity {@link SeverityLevel}
     *  @return Color
     */
    public static Color getColor(final SeverityLevel severity)
    {
        return severity_colors[severity.ordinal()];
    }

    /** @param severity {@link SeverityLevel}
     *  @return Color
     */
    public static Color getAlarmAreaPanelColor(final SeverityLevel severity)
    {
        return alarm_area_panel_severity_colors[severity.ordinal()];
    }

    /** @param severity {@link SeverityLevel}
     *  @return Icon, may be <code>null</code>
     */
    public static Image getIcon(final SeverityLevel severity)
    {
        return severity_icons[severity.ordinal()];
    }

    /** @param severity {@link SeverityLevel}
     *  @return Color, may be <code>null</code>
     */
    public static Color getBackgroundColor(final SeverityLevel severity)
    {
        return severity_background_colors[severity.ordinal()];
    }

    /** @param severity {@link SeverityLevel}
     *  @return Background, may be <code>null</code>
     */
    public static Background getBackground(final SeverityLevel severity)
    {
        return severity_backgrounds[severity.ordinal()];
    }

    public static Color getDisabledColor()
    {
        return disabled_color;
    }

    public static Background getDisabledBackground()
    {
        return disabled_background;
    }

    /** @param severity {@link SeverityLevel}
     *  @return Background, may be <code>null</code>
     */
    public static Color getLegacyTableBackground(final SeverityLevel severity)
    {
        return legacy_table_severity_backgrounds[severity.ordinal()];
    }

    /** @param severity {@link SeverityLevel}
     *  @return Background, may be <code>null</code>
     */
    public static Color getAlarmAreaPanelBackgroundColor(final SeverityLevel severity)
    {
        return alarm_area_panel_severity_backgrounds[severity.ordinal()];
    }

    /** Verify authorization, qualified by model's current config
     *  @param model Alarm client model
     *  @param authorization Authorization name
     *  @return <code>true</code> if the user has authorization
     */
    private static boolean haveQualifiedAuthorization(final AlarmClient model, final String authorization)
    {
        if (model != null)
        {   // Check for authorization specific to this alarm model
            final String qualified = authorization + "." + model.getRoot().getName();
            if (AuthorizationService.isAuthorizationDefined(qualified))
                return AuthorizationService.hasAuthorization(qualified);
        }
        return AuthorizationService.hasAuthorization(authorization);
    }

    /** Verify acknowledge action through authorization service.
     *  @param model Alarm client model
     *  @return <code>true</code> if the user has authorization to acknowledge.
     */
    public static boolean mayAcknowledge(final AlarmClient model)
    {
        return haveQualifiedAuthorization(model, "alarm_ack");
    }

    /** Verify configure action through authorization service.
     *  @param model Alarm client model
     *  @return <code>true</code> if the user has authorization to configure.
     */
    public static boolean mayConfigure(final AlarmClient model)
    {
        return haveQualifiedAuthorization(model, "alarm_config");
    }

    /** Verify modify mode action through authorization service.
     *  @param model Alarm client model
     *  @return <code>true</code> if the user has authorization to modify maintenance/normal mode.
     */
    public static boolean mayModifyMode(final AlarmClient model)
    {
        return haveQualifiedAuthorization(model, "alarm_mode");
    }

    /** Verify disable_notify action through authorization service.
     *  @param model Alarm client model
     *  @return <code>true</code> if the user has authorization to disable notifications.
     */
    public static boolean mayDisableNotify(final AlarmClient model)
    {
        return haveQualifiedAuthorization(model, "alarm_notify");
    }

    public static Background getAlarmClientStateBackground(final AlarmClientState state) {
        final Color color = switch (state) {
            case CONNECTING -> Color.DARKCYAN;
            case LOADING -> Color.DARKBLUE;
            case NO_INITIAL_KAFKA_CONNECTION ->  Color.DARKRED;
            case NO_KAFKA_CONNECTION -> Color.DARKRED;
            case CONNECTED -> Color.GREEN;
            case NO_ALARMSERVER_CONNECTION -> Color.DARKRED;
            case CLIENT_ERROR -> Color.DARKGOLDENROD;
            case CLIENT_SHUT_DOWN -> Color.DARKVIOLET;
        };
        return new Background(new BackgroundFill(color, CornerRadii.EMPTY, Insets.EMPTY));
    }

    /** @return Label that that indicates the server status, initially showing {@link AlarmClientState.CONNECTING} */
    public static Label createAlarmClientStateLabel()
    {
        return createAlarmClientStateLabel(AlarmClientState.CONNECTING);
    }

    /** @return Label that indicates the given server state */
    public static Label createAlarmClientStateLabel(final AlarmClientState state)
    {
        final Label noServer = new Label(state.getDisplayName());
        noServer.setTextFill(Color.WHITE);
        noServer.setBackground(getAlarmClientStateBackground(state));
        return noServer;
    }
}
