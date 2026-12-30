/*
 * Copyright (C) 2026 European Spallation Source ERIC.
 *
 */

package org.phoebus.applications.saveandrestore.ui.contextmenu;

import javafx.application.Platform;
import javafx.collections.ObservableList;
import org.phoebus.applications.saveandrestore.Messages;
import org.phoebus.applications.saveandrestore.Preferences;
import org.phoebus.applications.saveandrestore.model.Node;
import org.phoebus.applications.saveandrestore.model.NodeType;
import org.phoebus.applications.saveandrestore.ui.RestoreMode;
import org.phoebus.applications.saveandrestore.ui.SaveAndRestoreBaseController;
import org.phoebus.ui.javafx.ImageCache;

public class RestoreMenuItem extends SaveAndRestoreMenuItem {

    public RestoreMenuItem(SaveAndRestoreBaseController saveAndRestoreBaseController, ObservableList<Node> selectedItemsProperty, Runnable onAction) {
        super(saveAndRestoreBaseController, selectedItemsProperty, onAction);
        setText(Messages.restore);
        setGraphic(ImageCache.getImageView(RestoreMenuItem.class, "/icons/save-and-restore/restore.png"));
    }

    @Override
    public void configure() {
        disableProperty().set(saveAndRestoreBaseController.getUserIdentity().isNull().get() ||
                selectedItemsProperty.size() != 1 ||
                (!selectedItemsProperty.getFirst().getNodeType().equals(NodeType.SNAPSHOT) &&
                        !selectedItemsProperty.getFirst().getNodeType().equals(NodeType.COMPOSITE_SNAPSHOT)));
        if(RestoreMode.SERVICE_RESTORE.equals(Preferences.default_restore_mode)){
            checkServerRestoreAuthorization();
        }
    }

    private void checkServerRestoreAuthorization() {
        saveAndRestoreBaseController
                .checkServerRestoreAuthorization(isAuthorized -> Platform.runLater(() -> disableProperty().set(!isAuthorized)));
    }
}
