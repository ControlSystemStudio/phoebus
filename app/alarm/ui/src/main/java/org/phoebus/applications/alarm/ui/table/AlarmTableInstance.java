/*******************************************************************************
 * Copyright (c) 2018-2020 Oak Ridge National Laboratory.
 * All rights reserved. This program and the accompanying materials
 * are made available under the terms of the Eclipse Public License v1.0
 * which accompanies this distribution, and is available at
 * http://www.eclipse.org/legal/epl-v10.html
 ******************************************************************************/
package org.phoebus.applications.alarm.ui.table;

import static org.phoebus.applications.alarm.AlarmSystem.logger;

import java.net.URI;
import java.util.Arrays;
import java.util.concurrent.CompletableFuture;
import java.util.logging.Level;

import org.apache.kafka.common.KafkaException;
import org.phoebus.applications.alarm.AlarmSystem;
import org.phoebus.applications.alarm.client.AlarmClient;
import org.phoebus.applications.alarm.client.AlarmClientState;
import org.phoebus.applications.alarm.ui.AlarmConfigSelector;
import org.phoebus.applications.alarm.ui.AlarmURI;
import org.phoebus.framework.persistence.Memento;
import org.phoebus.framework.spi.AppDescriptor;
import org.phoebus.framework.spi.AppInstance;
import org.phoebus.ui.docking.DockItemWithInput;
import org.phoebus.ui.docking.DockPane;

import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.control.Label;

/** Alarm table application instance (singleton)
 *  @author Kay Kasemir
 */
@SuppressWarnings("nls")
class AlarmTableInstance implements AppInstance
{
    private final AlarmTableApplication app;

    private String server = null, config_name = null;
    private AlarmClient client;
    private AlarmTableUI table;
    private AlarmTableMediator mediator;
    private final DockItemWithInput tab;

    /** @param app Application info
     *  @param input Input to instance
     *  @throws Exception on error
     */
    public AlarmTableInstance(final AlarmTableApplication app, final URI input) throws Exception
    {
        this.app = app;
        tab = new DockItemWithInput(this, create(input), input, null, null);
        Platform.runLater(() -> tab.setLabel(config_name + " " + app.getDisplayName()));
        tab.addCloseCheck(() ->
        {
            dispose().join();
            return CompletableFuture.completedFuture(true);
        });
        DockPane.getActiveDockPane().addTab(tab);
    }

    @Override
    public AppDescriptor getAppDescriptor()
    {
        return app;
    }

    /** Create UI for input, starts alarm client
     *
     *  @param input Alarm URI, will be parsed into `server` and `config_name`
     *  @return Alarm UI
     *  @throws Exception
     */
    private Node create(final URI input) throws Exception
    {
        final String[] parsed = AlarmURI.parseAlarmURI(input);
        server = AlarmSystem.server;
        config_name = Arrays.stream(AlarmSystem.config_names).anyMatch(config_name -> config_name.equals(parsed[1])) ? parsed[1] : AlarmSystem.config_name;

        try
        {
            try {
                client = new AlarmClient(server, config_name, AlarmSystem.kafka_properties);
            }
            catch (KafkaException e) {
                logger.log(Level.SEVERE, "Failed to connect to Kafka server: " + e.getMessage());
            }

            table = new AlarmTableUI(client);
            if (AlarmSystem.config_names.length > 0)
            {
                final AlarmConfigSelector configs = new AlarmConfigSelector(config_name, this::changeConfig);
                // Place after "Active Alarms: 12" and strut
                table.getToolbar().getItems().add(2, configs);
            }

            if (client != null) {
                mediator = new AlarmTableMediator(client, table);
                client.addListener(mediator);
                client.start();
            } else {
                // Failed to construct the client; notify the user there's an error
                table.setAlarmClientState(AlarmClientState.CLIENT_ERROR);
            }

            return table;
        }
        catch (Exception ex)
        {
            logger.log(Level.WARNING, "Cannot create alarm table for " + input, ex);
            return new Label("Cannot create alarm table for " + input);
        }
    }

    private void changeConfig(final String new_config_name)
    {
        dispose(); // Don't wait on future; shut down in background

        try
        {
            // Use same server name, but new config_name
            final URI new_input = AlarmURI.createURI(server, new_config_name);
            tab.setContent(create(new_input));
            tab.setInput(new_input);
            Platform.runLater(() -> tab.setLabel(config_name + " " + app.getDisplayName()));
        }
        catch (Exception ex)
        {
            logger.log(Level.WARNING, "Cannot switch alarm table to " + config_name, ex);
        }
    }

    @Override
    public void restore(final Memento memento)
    {
        table.restore(memento);
    }

    @Override
    public void save(final Memento memento)
    {
        table.save(memento);
    }

    private CompletableFuture<Void> dispose()
    {
        if (client == null)
            return CompletableFuture.completedFuture(null);

        client.removeListener(mediator);
        mediator = null;

        final CompletableFuture<Void> future = client.shutdownAsync();
        client = null;
        return future;
    }
}
