/*******************************************************************************
 * Copyright (c) 2018-2023 Oak Ridge National Laboratory.
 * All rights reserved. This program and the accompanying materials
 * are made available under the terms of the Eclipse Public License v1.0
 * which accompanies this distribution, and is available at
 * http://www.eclipse.org/legal/epl-v10.html
 *******************************************************************************/
package org.phoebus.applications.alarm.ui.tree;

import static org.phoebus.applications.alarm.AlarmSystem.logger;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.Predicate;
import java.util.logging.Level;
import java.util.stream.Collectors;

import javafx.beans.property.SimpleBooleanProperty;
import javafx.beans.property.SimpleObjectProperty;
import javafx.beans.InvalidationListener;
import javafx.beans.value.ChangeListener;
import javafx.collections.FXCollections;
import javafx.collections.ListChangeListener;
import javafx.event.EventHandler;
import javafx.scene.control.Menu;
import javafx.scene.control.Alert;
import javafx.scene.control.ButtonType;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.SplitPane;
import javafx.scene.control.ToggleButton;
import javafx.scene.input.KeyEvent;
import javafx.stage.Modality;
import javafx.geometry.Insets;
import javafx.scene.Node;
import javafx.scene.layout.HBox;
import org.phoebus.applications.alarm.client.AlarmClient;
import org.phoebus.applications.alarm.client.AlarmClientLeaf;
import org.phoebus.applications.alarm.client.AlarmClientListener;
import org.phoebus.applications.alarm.client.AlarmClientNode;
import org.phoebus.applications.alarm.client.AlarmClientState;
import org.phoebus.applications.alarm.model.AlarmTreeItem;
import org.phoebus.applications.alarm.model.BasicState;
import org.phoebus.applications.alarm.model.SeverityLevel;
import org.phoebus.applications.alarm.ui.AlarmContextMenuHelper;
import org.phoebus.applications.alarm.ui.AlarmUI;
import org.phoebus.applications.alarm.ui.Messages;
import org.phoebus.applications.alarm.ui.config.AlarmTreeAlarmConfigPanel;
import org.phoebus.applications.alarm.ui.config.AlarmTreeNodeConfigPanel;
import org.phoebus.applications.alarm.ui.config.AlarmTreeConfigPanel;
import org.phoebus.framework.selection.Selection;
import org.phoebus.framework.selection.SelectionService;
import org.phoebus.ui.application.ContextMenuService;
import org.phoebus.ui.application.SaveSnapshotAction;
import org.phoebus.ui.dialog.DialogHelper;
import org.phoebus.ui.docking.DockPane;
import org.phoebus.ui.javafx.ClearingTextField;
import org.phoebus.ui.javafx.ImageCache;
import org.phoebus.ui.javafx.PrintAction;
import org.phoebus.ui.javafx.Screenshot;
import org.phoebus.ui.javafx.ToolbarHelper;
import org.phoebus.ui.javafx.TreeHelper;
import org.phoebus.ui.javafx.UpdateThrottle;
import org.phoebus.ui.selection.AppSelection;
import org.phoebus.ui.spi.ContextMenuEntry;
import org.phoebus.util.text.CompareNatural;

import javafx.application.Platform;
import javafx.collections.ObservableList;
import javafx.scene.control.Button;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.MenuItem;
import javafx.scene.control.SelectionMode;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.control.ToolBar;
import javafx.scene.control.Tooltip;
import javafx.scene.control.TreeItem;
import javafx.scene.control.TreeView;
import javafx.scene.image.ImageView;
import javafx.scene.input.ClipboardContent;
import javafx.scene.input.Dragboard;
import javafx.scene.input.TransferMode;
import javafx.scene.layout.BorderPane;


/** Tree-based UI for alarm configuration
 *
 *  <p>Implemented as {@link BorderPane}, but should be treated
 *  as generic JavaFX Node, only calling public methods
 *  defined on this class.
 *
 *  <p>The model (AlarmClient) and the AlarmTreeView are kept in
 *  sync by a lockstep between model and view updates. When the
 *  model is changed, it calls item[removed|added]. The AlarmClient
 *  then blocks until the method returns (i.e. until the UI has
 *  been updated) and then can move on to the next update. The
 *  exception to this is itemUpdated, which adds to a queue of
 *  items to be updated which is then regularly processed.
 *
 *  <p>When the tree is loading, we wait until we have caught up to all
 *  the incoming updates from Kafka before rendering the tree. This
 *  is primarily to avoid 2 issues: firstly, the tree can be slow to
 *  render due to how many updates are occuring especially if
 *  displaying via a remote desktop (ssh-X). Secondly, the way the
 *  tree loads can be visually confusing due to the order of the
 *  messages from Kafka not necessarily being a logical order.
 *
 *  <p>The alarm tree view thus starts in stages:
 *  1) Register model listener
 *  2) Wait for model to receive the bulk of initial additions and
 *     removals (loading state) - add/remove/update listener methods
 *     do nothing while the model is in the loading state
 *  3) Render the initial model to the UI
 *  4) The add/remove/update listeners now handle incoming changes
 *     and update the UI accordingly
 *
 *  @author Kay Kasemir
 */
@SuppressWarnings("nls")
public class AlarmTreeView extends BorderPane implements AlarmClientListener
{
    private enum AlarmStateFilter
    {
        DISABLED(leaf -> !leaf.isEnabled()),
        OK(leaf -> leaf.isEnabled() && leaf.getState().severity == SeverityLevel.OK),
        ACTIVE(leaf -> leaf.getState().severity.isActive()),
        ACKNOWLEDGED(leaf -> leaf.getState().severity.isAcknowledged());

        final Predicate<AlarmClientLeaf> predicate;

        AlarmStateFilter(final Predicate<AlarmClientLeaf> predicate)
        {
            this.predicate = predicate;
        }
    }

    private final Label alarm_client_state_label = AlarmUI.createAlarmClientStateLabel();

    private final TreeView<AlarmTreeItem<?>> tree_view = new TreeView<>();
    private final ScrollPane config_view = new ScrollPane();
    private AlarmTreeConfigPanel config_panel = null;

    /** Model with current alarm tree, sends updates */
    private final AlarmClient model;

    /** Item name that should be expanded and focused */
    private final String itemName;

    /** Map from alarm tree path to view's TreeItem */
    private final Map<String, TreeItem<AlarmTreeItem<?>>> path2view = new HashMap<>();

    /** Items to update, ordered by time of original update request
     *
     * SYNC on access
     */
    private final Set<String> item_paths_to_update = new LinkedHashSet<>();

    /** Throttle [5Hz] used for updates of existing items */
    private final UpdateThrottle throttle = new UpdateThrottle(200, TimeUnit.MILLISECONDS, this::performUpdates);

    private final SimpleBooleanProperty show_config_panel = new SimpleBooleanProperty();

    /**
     * List of paths to select when the item comes in from Kafka. This allows
     * us to automatically select items as the user adds them.
     *
     * The list is necessary because there is a delay between the user clicking
     * the button to add a new item, and the message with the new item arriving
     * at Kafka and then round-tripping back to the client and being displayed
     * in the UI.
     */
    private final ObservableList<String> incoming_paths_to_select = FXCollections.observableList(new ArrayList<>());

    private final List<String> filterExemptions = new ArrayList<>();

    private String searchTerm = null;

    private final List<ToggleButton> stateFilterButtons = new ArrayList<>();

    private final Set<AlarmStateFilter> activeStateFilters = EnumSet.noneOf(AlarmStateFilter.class);

    private static final SimpleObjectProperty<AlarmTreeItem<?>> clipboard = new SimpleObjectProperty<>(null);
    private static final SimpleBooleanProperty isClipboardCut = new SimpleBooleanProperty(false);

    /** @param model Model to represent. Must <u>not</u> be running, yet */
    public AlarmTreeView(final AlarmClient model) {
        this(model, null);
    }

    /**
     * @param model Model to represent. Must <u>not</u> be running, yet
     * @param itemName item name that should be expanded and focused
     */
    public AlarmTreeView(final AlarmClient model, final String itemName) {
        super();
        if (model.isRunning())
            throw new IllegalStateException("AlarmTreeView created with already running model");

        incoming_paths_to_select.addListener((ListChangeListener<? super String>) change -> {
            while (change.next()) {
                if (change.wasAdded()) {
                    tree_view.getSelectionModel().clearSelection();
                }
            }
        });

        this.model = model;
        this.itemName = itemName;

        tree_view.setShowRoot(false);
        tree_view.setCellFactory(view -> new AlarmTreeViewCell());
        tree_view.getSelectionModel().setSelectionMode(SelectionMode.MULTIPLE);

        config_view.getStylesheets().add(AlarmUI.class.getResource("alarm_node_config_editor.css").toExternalForm());
        config_view.setFitToWidth(true);

        addStateFilterButton(ImageCache.getImageView(AlarmUI.class, "/icons/filter_disabled.png"), AlarmStateFilter.DISABLED, Messages.filterDisabledAlarmsTooltip, "left-pill");
        addStateFilterButton(ImageCache.getImageView(AlarmUI.class, "/icons/filter_ok.png"), AlarmStateFilter.OK, Messages.filterOkAlarmsTooltip, "center-pill");
        addStateFilterButton(ImageCache.getImageView(AlarmUI.class, "/icons/filter_active.png"), AlarmStateFilter.ACTIVE, Messages.filterActiveAlarmsTooltip, "center-pill");
        addStateFilterButton(ImageCache.getImageView(AlarmUI.class, "/icons/filter_ack.png"), AlarmStateFilter.ACKNOWLEDGED, Messages.filterAcknowledgedAlarmsTooltip, "right-pill");

        setTop(createToolbar());
        setCenter(createMainPane());

        createContextMenu();
        addSelectSupport();
        addDragSupport();
        addKeyboardSupport();

        model.addListener(AlarmTreeView.this);

        // Caller will start the model once we return from constructor
    }

    private ToolBar createToolbar()
    {
        final ToggleButton show_config_panel_button = new ToggleButton("", ImageCache.getImageView(AlarmUI.class, "/icons/alarm_edit.png"));
        show_config_panel_button.setTooltip(new Tooltip(Messages.showHideConfigPanelTooltip));
        show_config_panel.bind(show_config_panel_button.selectedProperty());
        if (AlarmUI.mayConfigure(model)) {
            show_config_panel_button.setSelected(true);
        } else {
            show_config_panel_button.setDisable(true);
        }

        final Button collapse = new Button("",
                ImageCache.getImageView(AlarmUI.class, "/icons/collapse.png"));
        collapse.setTooltip(new Tooltip(Messages.collapseAlarmTree));
        collapse.setOnAction(event -> expandOrCollapseSelection(false));

        final Button expand = new Button("",
                ImageCache.getImageView(AlarmUI.class, "/icons/expand.png"));
        expand.setTooltip(new Tooltip(Messages.expandAlarmTree));
        expand.setOnAction(event -> expandOrCollapseSelection(true));

        final ClearingTextField searchBox = new ClearingTextField();
        searchBox.setPromptText(Messages.searchByPv);
        searchBox.setPrefWidth(300);

        final SimpleBooleanProperty revertingSearchText = new SimpleBooleanProperty(false);
        final Runnable onSearchBoxUpdated = () -> {
            if (revertingSearchText.get()) {
                return;
            }
            if (!canDiscardConfigPanel()) {
                // Restore previous search term
                revertingSearchText.set(true);
                searchBox.setText(searchTerm);
                revertingSearchText.set(false);
                return;
            }
            config_panel = null;
            this.searchTerm = searchBox.getText().isEmpty() ? null : searchBox.getText();
            onFilterUpdated();
        };
        // act as if button pressed when enter pressed
        searchBox.setOnAction(event -> onSearchBoxUpdated.run());
        searchBox.textProperty().addListener(_ ->
        {
            // act as if button pressed when text box cleared
            if (searchBox.getText().isEmpty())
                onSearchBoxUpdated.run();
        });

        final Button searchButton = new Button(Messages.search);
        searchButton.setOnAction(event -> onSearchBoxUpdated.run());

        final HBox stateFilterBox = new HBox();
        stateFilterBox.getChildren().addAll(stateFilterButtons);

        alarm_client_state_label.setPadding(new Insets(3));

        return new ToolBar(searchBox, searchButton, stateFilterBox, alarm_client_state_label, ToolbarHelper.createSpring(), show_config_panel_button, collapse, expand);
    }

    ToolBar getToolbar()
    {
        return (ToolBar) getTop();
    }

    private SplitPane createMainPane() {
        final SplitPane pane = new SplitPane(tree_view);

        final Runnable update_config_panel_visibility = () -> {
            if (show_config_panel.get() && tree_view.getSelectionModel().getSelectedItems().size() == 1) {
                if (!pane.getItems().contains(config_view)) {
                    pane.getItems().add(config_view);
                }
            } else {
                pane.getItems().remove(config_view);
            }
            tree_view.requestFocus();
        };
        update_config_panel_visibility.run();
        show_config_panel.addListener(_ -> update_config_panel_visibility.run());
        tree_view.getSelectionModel().getSelectedItems().addListener((InvalidationListener) _ -> update_config_panel_visibility.run());
        return pane;
    }

    /** Recursively updates the tree so that it only shows the items matching the search.
     *
     * This is done bottom-up, by recursing down to the leaf nodes initially to determine
     * which ones should be visible, and then returning up the tree and reconstructing the
     * child list of each node to show only the components that should be visible.
     */
    private boolean propagateVisibilityDownTree(final TreeItem<AlarmTreeItem<?>> item) {
        final List<AlarmTreeItem<?>> children = item.getValue().getChildren();
        final List<TreeItem<AlarmTreeItem<?>>> visible = children.stream()
                .map(child -> path2view.get(child.getPathName()))
                .filter(Objects::nonNull)
                .filter(this::propagateVisibilityDownTree)
                .toList();
        item.getChildren().setAll(visible);
        return shouldDisplay(item);
    }

    /** Ensures that an item is shown if it matches the search term, and not shown if it does not.
     *
     * This is done by determining whether the current node should be visible, and then propagating
     * up the tree to ensure all the parent nodes are also only visible if they match the search term.
     * This does not consider child nodes; it's intended to be called when a single node is added or
     * updated to minimise state updates.
     */
    private void propagateVisibilityUpTree(final TreeItem<AlarmTreeItem<?>> item)
    {
        final AlarmTreeItem<?> modelParent = item.getValue().getParent();
        if (modelParent == null) {
            return; // root
        }

        final TreeItem<AlarmTreeItem<?>> actualParent = path2view.get(modelParent.getPathName());
        if (actualParent == null) {
            return;
        }

        final boolean shouldDisplay = shouldDisplay(item);
        final TreeItem<AlarmTreeItem<?>> currentParent = item.getParent();
        if (shouldDisplay && currentParent == null) {
            // should display but does not have a parent (so will not be displayed)
            addChildToParent(actualParent, item);
            propagateVisibilityUpTree(actualParent);
        } else if (!shouldDisplay && currentParent != null) {
            // should not display but has a parent (so will be displayed)
            actualParent.getChildren().remove(item);
            propagateVisibilityUpTree(actualParent);
        }
    }

    private boolean shouldDisplay(final TreeItem<AlarmTreeItem<?>> item)
    {
        if (filterExemptions.contains(item.getValue().getPathName())) {
            return true;
        }

        final boolean hasVisibleChildren = !item.getChildren().isEmpty();
        if (hasVisibleChildren) {
            return true;
        }

        // At this point, the item must match both the search and the filter to be displayed
        final boolean matchesSearch = searchTerm == null || item.getValue() instanceof final AlarmClientLeaf leaf
                && leaf.getName().toLowerCase().contains(searchTerm.toLowerCase());
        if (!matchesSearch) {
            return false;
        }

        // no filters selected = show everything
        // 1 or more filters = show only stuff matching at least one filter
        final boolean matchesAnyFilter = activeStateFilters.isEmpty() || item.getValue() instanceof final AlarmClientLeaf leaf && activeStateFilters.stream()
                .anyMatch(filter -> filter.predicate.test(leaf));
        return matchesAnyFilter;
    }

    /**
     * Adds a child TreeItem to a parent TreeItem, ensuring the order is preserved
     *
     * @param view_parent
     * @param view_item
     */
    private static void addChildToParent(final TreeItem<AlarmTreeItem<?>> view_parent, final TreeItem<AlarmTreeItem<?>> view_item)
    {
        // Keep sorted by inserting at appropriate index
        final List<TreeItem<AlarmTreeItem<?>>> items = view_parent.getChildren();
        final int index = Collections.binarySearch(items, view_item,
                (a, b) -> CompareNatural.compareTo(a.getValue().getName(),
                        b.getValue().getName()));
        if (index < 0)
            items.add(-index - 1, view_item);
        else
            items.add(index, view_item);
    }

    /** Collapses or expands (depending on the value of expand) the
     *  given component, plus all of its children recursively.
     */
    private void expandOrCollapse(final TreeItem<AlarmTreeItem<?>> component, final boolean expand)
    {
        if (component != tree_view.getRoot()) {
            component.setExpanded(expand);
        }

        final List<AlarmTreeItem<?>> children = component.getValue().getChildren();
        if (!children.isEmpty()) {
            for (final AlarmTreeItem<?> child : children) {
                // We use path2view.get because component might have hidden children, which we still want to expand/collapse
                final TreeItem<AlarmTreeItem<?>> view_item = path2view.get(child.getPathName());
                if (view_item != null) {
                    expandOrCollapse(view_item, expand);
                }
            }
        }
    }

    /** Reads the selection and collapses or expands (depending on the
     *  value of expand) the selected components. If leaf nodes are
     *  selected, their parents are collapsed.
     */
    private void expandOrCollapseSelection(final boolean expand) {
        // We clone the selection because we might be about to modify it
        final List<TreeItem<AlarmTreeItem<?>>> selected = tree_view.getSelectionModel().getSelectedItems().stream().toList();
        if (selected.isEmpty()) {
            expandOrCollapse(tree_view.getRoot(), expand);
        } else {
            for (final TreeItem<AlarmTreeItem<?>> item : selected) {
                expandOrCollapse(item.getValue() instanceof AlarmClientLeaf ? item.getParent() : item, expand);
            }
        }
    }

    private TreeItem<AlarmTreeItem<?>> createViewItem(final AlarmTreeItem<?> model_item)
    {
        // Create view item for model item itself
        final TreeItem<AlarmTreeItem<?>> view_item = new TreeItem<>(model_item);
        final TreeItem<AlarmTreeItem<?>> previous = path2view.put(model_item.getPathName(), view_item);
        if (previous != null)
            throw new IllegalStateException("Found existing view item for " + model_item.getPathName());

        // Create view items for model item's children
        for (final AlarmTreeItem<?> model_child : model_item.getChildren())
            view_item.getChildren().add(createViewItem(model_child));

        return view_item;
    }

    // AlarmClientModelListener
    @Override
    public void alarmClientStateChanged(final AlarmClientState oldState, final AlarmClientState state)
    {
        if (oldState == AlarmClientState.LOADING && state == AlarmClientState.CONNECTED) {
            runLaterAndWait(() -> {
                // Represent model that should by now be fairly complete
                tree_view.setRoot(createViewItem(model.getRoot()));

                // expand tree item if it matches item name
                if (tree_view.getRoot() != null && itemName != null) {
                    for (final TreeItem<AlarmTreeItem<?>> treeItem : tree_view.getRoot().getChildren()) {
                        if (treeItem.getValue().getName().equals(itemName)) {
                            expandOrCollapse(treeItem, true);
                            break;
                        }
                    }
                }
            });
        }

        runLaterAndWait(() -> {
            alarm_client_state_label.setBackground(AlarmUI.getAlarmClientStateBackground(state));
            alarm_client_state_label.setText(state.getDisplayName());
        });
    }

    // AlarmClientModelListener
    @Override
    public void serverModeChanged(final boolean maintenance_mode)
    {
        // NOP
    }

    // AlarmClientModelListener
    @Override
    public void serverDisableNotifyChanged(final boolean disable_notify)
    {
        // NOP
    }

    // AlarmClientModelListener
    @Override
    public void itemAdded(final AlarmTreeItem<?> item)
    {
        if (model.getState().isInitialState())
            return;

        runLaterAndWait(() -> {
            // Parent must already exist
            final AlarmTreeItem<BasicState> model_parent = item.getParent();
            final TreeItem<AlarmTreeItem<?>> view_parent = path2view.get(model_parent.getPathName());

            if (view_parent == null) {
                throw new IllegalStateException("Missing parent view item for " + item.getPathName());
            }
            final TreeItem<AlarmTreeItem<?>> view_item = createViewItem(item);

            final boolean is_incoming_item = incoming_paths_to_select.remove(item.getPathName());

            if (is_incoming_item && view_item.getParent() == null) {
                filterExemptions.add(view_item.getValue().getPathName());
            }

            propagateVisibilityUpTree(view_item);
            // Special case: 1 - empty component added, 2 - alarm added to that component. If the filter
            // does not match the leaf, the component should now be hidden... but propagateVisibilityUpTree
            // short circuits, so the parent's visibility is never updated
            propagateVisibilityUpTree(view_parent);

            if (is_incoming_item) {
                view_item.getParent().setExpanded(true);
                tree_view.getSelectionModel().select(view_item);

                // JavaFX's selection/focus model continue to cause issues... In this
                // case, selecting the item above does not focus it and due to how
                // focusing works off indices, the incorrect item is selected. We
                // manually defocus by passing -1 to avoid this problem (no, trying
                // to select the same index still as the selected item does not work
                // as expected. I am not sure why)
                tree_view.getFocusModel().focus(-1);
            }
        });
    }

    // AlarmClientModelListener
    @Override
    public void itemRemoved(final AlarmTreeItem<?> item)
    {
        if (model.getState().isInitialState())
            return;

        // Processing UI add/remove updates one-at-a-time prevents a whole host of potential
        // race conditions and throttles large batches of updates to a rate that the UI can handle
        runLaterAndWait(() -> {
            // Clear clipboard if we are removing clipboard's item
            if (clipboard.get() != null && clipboard.get().getPathName().equals(item.getPathName())) {
                clipboard.set(null);
            }

            // Remove item and all sub-items from model2ui
            final TreeItem<AlarmTreeItem<?>> view_item = removeViewItems(item);
            if (view_item == null)
                throw new IllegalStateException("No view item for " + item.getPathName());

            // Close panel if this item is being edited
            if (config_panel != null && config_panel.getPathName().equals(item.getPathName())) {
                if (config_panel.isConfigChanged()) {
                    // Only show alert if the user has made changes
                    final Alert alert = new Alert(Alert.AlertType.ERROR, "", ButtonType.OK);
                    DialogHelper.positionDialog(alert, tree_view, 0, 0);
                    alert.setHeaderText(Messages.itemDeletedOnServer);
                    alert.initModality(Modality.WINDOW_MODAL);
                    alert.show();
                }

                config_panel = null;
                config_view.setContent(null);
                tree_view.getSelectionModel().clearSelection();
            }

            // Can only locate the parent view item on UI thread,
            // because item might just have been created by itemAdded() event
            // and won't be on the screen until UI thread runs.
            final TreeItem<AlarmTreeItem<?>> view_parent = view_item.getParent();
            if (view_parent != null)
            {
                view_parent.getChildren().remove(view_item);
                propagateVisibilityUpTree(view_parent);
            }
        });
    }

    /** @param item Item for which the TreeItem should be removed from path2view. Recurses to all child entries.
     *  @return TreeItem for 'item'
     */
    private TreeItem<AlarmTreeItem<?>> removeViewItems(final AlarmTreeItem<?> item)
    {
        final TreeItem<AlarmTreeItem<?>> view_item = path2view.remove(item.getPathName());

        for (final AlarmTreeItem<?> child : item.getChildren())
            removeViewItems(child);

        return view_item;
    }

    // AlarmClientModelListener
    @Override
    public void itemUpdated(final AlarmTreeItem<?> item)
    {
        if (model.getState().isInitialState()) {
            return;
        }

        // UI update of existing item, i.e.
        //  Platform.runLater(() -> TreeHelper.triggerTreeItemRefresh(view_item));
        // is throttled.
        // If several items update, they're all redrawn in one Platform call,
        // and rapid updates of the same item are merged into just one final update
        // We push the path instead of the view item in case the view item is removed
        // between now and the update being handled.
        synchronized (item_paths_to_update)
        {
            item_paths_to_update.add(item.getPathName());
        }
        throttle.trigger();
    }

    /** Called by throttle to perform accumulated updates */
    private void performUpdates()
    {
        // Drain items to update in one go; we will process it later on the UI thread
        final String[] view_item_paths;
        synchronized (item_paths_to_update)
        {
            view_item_paths = item_paths_to_update.toArray(new String[item_paths_to_update.size()]);
            item_paths_to_update.clear();
        }

        Platform.runLater(() -> {
            for (final String path : view_item_paths) {
                final TreeItem<AlarmTreeItem<?>> item = path2view.get(path);
                if (item != null) {
                    TreeHelper.triggerTreeItemRefresh(item);
                }
            }
        });
    }

    /** Context menu, details depend on selected items */
    private void createContextMenu()
    {
        final ContextMenu menu = new ContextMenu();

        tree_view.setOnContextMenuRequested(event ->
        {
            final ObservableList<MenuItem> menu_items = menu.getItems();
            menu_items.clear();

            final List<AlarmTreeItem<?>> selection = tree_view.getSelectionModel().getSelectedItems().stream().map(TreeItem::getValue).collect(Collectors.toList());

            // Add guidance etc.
            new AlarmContextMenuHelper().addSupportedEntries(tree_view, model, menu, selection);
            if (!menu_items.isEmpty())
                menu_items.add(new SeparatorMenuItem());

            if (AlarmUI.mayConfigure(model))
            {
                final Menu manageMenu = new Menu();
                manageMenu.setText(Messages.manageItems);
                manageMenu.setGraphic(ImageCache.getImageView(AlarmUI.class, "/icons/edit.png"));
                final ObservableList<MenuItem> manageMenuItems = manageMenu.getItems();

                if (selection.isEmpty()) {
                    // Add first item to empty config
                    manageMenuItems.add(new CreateNodeAction(tree_view, model, model.getRoot(), incoming_paths_to_select));
                    manageMenuItems.add(new CreateAlarmsAction(tree_view, model, model.getRoot(), incoming_paths_to_select));
                }
                else if (selection.size() == 1)
                {
                    final AlarmTreeItem<?> item = selection.get(0);
                    final AlarmTreeItem<?> parent = item instanceof AlarmClientNode ? item : item.getParent();
                    final TreeItem<AlarmTreeItem<?>> viewParent = path2view.get(parent.getPathName());

                    manageMenuItems.add(new CreateNodeAction(tree_view, model, parent, incoming_paths_to_select));
                    manageMenuItems.add(new CreateAlarmsAction(tree_view, model, parent, incoming_paths_to_select));

                    manageMenuItems.add(new CopyItemAction(tree_view, clipboard, isClipboardCut, item));
                    manageMenuItems.add(new CutItemAction(tree_view, clipboard, isClipboardCut, item));
                    manageMenuItems.add(new PasteItemAction(tree_view, model, viewParent, clipboard, isClipboardCut.get(), incoming_paths_to_select));

                    manageMenuItems.add(new RenameTreeItemAction(tree_view, model, item, incoming_paths_to_select));

                    if (item instanceof AlarmClientLeaf)
                        manageMenuItems.add(new DuplicatePVAction(tree_view, model, (AlarmClientLeaf) item, incoming_paths_to_select));

                    manageMenuItems.add(new MoveTreeItemAction(tree_view, model, item, incoming_paths_to_select));
                }

                if (!selection.isEmpty())
                {
                    manageMenuItems.add(new RemoveComponentAction(tree_view, model, selection, this));
                }

                menu_items.add(manageMenu);

                menu_items.add(new EnableAction(tree_view, model, selection));
                final boolean anyNodeSelected = selection.stream().anyMatch(x -> x instanceof AlarmClientNode);
                menu_items.add(new DisableAction(tree_view, model, anyNodeSelected && isFilterApplied(), selection));
            }

            menu_items.add(new SeparatorMenuItem());
            menu_items.add(new PrintAction(tree_view));
            menu_items.add(new SaveSnapshotAction(DockPane.getActiveDockPane()));

            // Add context menu actions based on the selection (i.e. email, logbook, etc...)
            final Selection originalSelection = SelectionService.getInstance().getSelection();
            final List<AppSelection> newSelection = List.of(AppSelection.of(tree_view, "Alarm Screenshot", "See alarm tree screenshot", () -> Screenshot.imageFromNode(tree_view)));
            SelectionService.getInstance().setSelection("AlarmTree", newSelection);
            final List<ContextMenuEntry> supported = ContextMenuService.getInstance().listSupportedContextMenuEntries();
            for (final ContextMenuEntry action : supported) {
                final MenuItem menuItem = new MenuItem(action.getName(), new ImageView(action.getIcon()));
                menuItem.setOnAction((e) -> {
                    try {
                        SelectionService.getInstance().setSelection("AlarmTree", newSelection);
                        action.call(tree_view, SelectionService.getInstance().getSelection());
                    } catch (final Exception ex) {
                        logger.log(Level.WARNING, "Failed to execute " + action.getName() + " from AlarmTree.", ex);
                    }
                });
                menu_items.add(menuItem);
            }
            SelectionService.getInstance().setSelection("AlarmTree", originalSelection);

            menu.show(tree_view.getScene().getWindow(), event.getScreenX(), event.getScreenY());
        });
    }

    private void addSelectSupport()
    {
        final var listener = new SimpleObjectProperty<ChangeListener<TreeItem<AlarmTreeItem<?>>>>();
        listener.set((_, oldSelection, _) -> {
            if (canDiscardConfigPanel()) {
                refreshConfigPanel();
                return;
            }
            // Cannot discard panel so we must preserve the previous selection
            tree_view.getSelectionModel().selectedItemProperty().removeListener(listener.get());
            tree_view.getSelectionModel().clearSelection();
            tree_view.getSelectionModel().select(oldSelection);
            tree_view.getSelectionModel().selectedItemProperty().addListener(listener.get());
        });
        tree_view.getSelectionModel().selectedItemProperty().addListener(listener.get());
    }

    /** For leaf nodes, drag PV name */
    private void addDragSupport()
    {
        tree_view.setOnDragDetected(event ->
        {
            final ObservableList<TreeItem<AlarmTreeItem<?>>> items = tree_view.getSelectionModel().getSelectedItems();
            if (items.size() != 1)
                return;
            final AlarmTreeItem<?> item = items.get(0).getValue();
            if (! (item instanceof AlarmClientLeaf))
                return;
            final Dragboard db = tree_view.startDragAndDrop(TransferMode.COPY);
            final ClipboardContent content = new ClipboardContent();
            content.putString(item.getName());
            db.setContent(content);
            event.consume();
        });
    }

    private void addKeyboardSupport()
    {
        final EventHandler<? super KeyEvent> handler = event -> {
            final TreeItem<AlarmTreeItem<?>> selectedViewItem = tree_view.getSelectionModel().getSelectedItem();
            final List<AlarmTreeItem<?>> selectedValues = tree_view.getSelectionModel()
                    .getSelectedItems()
                    .stream()
                    .map(TreeItem::getValue)
                    .collect(Collectors.toList());

            switch (event.getCode()) {
                case ESCAPE -> tree_view.getSelectionModel().clearSelection();
                case DELETE -> new RemoveComponentAction(tree_view, model, selectedValues, this).fire();
                case C -> {
                    if (event.isControlDown() && selectedViewItem != null) {
                        new CopyItemAction(tree_view, clipboard, isClipboardCut, selectedViewItem.getValue()).fire();
                    }
                }
                case X -> {
                    if (event.isControlDown() && selectedViewItem != null) {
                        new CutItemAction(tree_view, clipboard, isClipboardCut, selectedViewItem.getValue()).fire();
                    }
                }
                case V -> {
                    if (event.isControlDown() && selectedViewItem != null) {
                        final TreeItem<AlarmTreeItem<?>> parent = selectedViewItem.getValue() instanceof AlarmClientNode ? selectedViewItem : selectedViewItem.getParent();
                        new PasteItemAction(tree_view, model, parent, clipboard, isClipboardCut.get(), incoming_paths_to_select).fire();
                    }
                }
                case S -> {
                    if (event.isControlDown() && config_panel != null) {
                        config_panel.saveChanges(model);
                        event.consume();
                    }
                }
                case null, default -> {}
            }
        };
        tree_view.setOnKeyPressed(handler);
        config_view.setOnKeyPressed(handler);
    }

    /** Returns true if the user has not made any edits in the config panel. Otherwise, prompts the user
     *  to confirm whether they want to discard their changes.
     */
    private boolean canDiscardConfigPanel() {
        if (config_panel == null || !config_panel.isConfigChanged()) {
            return true;
        }
        final Alert alert = new Alert(Alert.AlertType.WARNING, "", ButtonType.NO, ButtonType.YES);
        DialogHelper.positionDialog(alert, tree_view, -100, -50);
        alert.setHeaderText(Messages.discardChangesPrompt);
        alert.initModality(Modality.WINDOW_MODAL);
        return alert.showAndWait().orElse(null) == ButtonType.YES;
    }

    private void addStateFilterButton(final Node graphic, final AlarmStateFilter filter, final String tooltip, final String pillClass)
    {
        final ToggleButton toggleButton = new ToggleButton();
        toggleButton.setGraphic(graphic);
        toggleButton.setTooltip(new Tooltip(tooltip));
        toggleButton.getStyleClass().add(pillClass);
        final SimpleObjectProperty<InvalidationListener> listener = new SimpleObjectProperty<>();
        listener.set(_ -> {
            if (!canDiscardConfigPanel()) {
                // Reset button to original toggled state
                toggleButton.selectedProperty().removeListener(listener.get());
                toggleButton.setSelected(!toggleButton.isSelected());
                toggleButton.selectedProperty().addListener(listener.get());
                return;
            }

            config_panel = null;

            if (toggleButton.isSelected()) {
                activeStateFilters.add(filter);
            } else {
                activeStateFilters.remove(filter);
            }

            onFilterUpdated();
        });
        toggleButton.selectedProperty().addListener(listener.get());
        stateFilterButtons.add(toggleButton);
    }

    private boolean isFilterApplied() {
        return !activeStateFilters.isEmpty() || searchTerm != null;
    }

    private void onFilterUpdated() {
        filterExemptions.clear();
        propagateVisibilityDownTree(tree_view.getRoot());
        tree_view.getSelectionModel().clearSelection();
    }

    /** Creates and displays a config panel for the selected item, or hides the panel if no item is present */
    private void refreshConfigPanel()
    {
        final ObservableList<TreeItem<AlarmTreeItem<?>>> items = tree_view.getSelectionModel().getSelectedItems();
        final AlarmTreeItem<?> selected = items.size() == 1 ? items.getFirst().getValue() : null;

        this.config_panel = switch (selected) {
            case final AlarmClientNode node -> new AlarmTreeNodeConfigPanel(node);
            case final AlarmClientLeaf alarm -> new AlarmTreeAlarmConfigPanel(alarm);
            case null, default -> null;
        };

        config_view.setContent(config_panel);

        if (config_panel != null) {
            config_panel.discardButton.setOnAction(_ -> refreshConfigPanel());
            config_panel.saveButton.setOnAction(_ -> config_panel.saveChanges(model));
        }
    }

    public void forceClosePanel() {
        if (config_panel != null) {
            config_view.setContent(null);
            config_panel = null;
        }
    }

    /** Runs the given runnable on the UI thread and then blocks until the runnable has been executed */
    private static void runLaterAndWait(final Runnable runnable) {
        if (Platform.isFxApplicationThread()) {
            // Just in case; prevent deadlocks caused by calling Platform.runLater recursively and then blocking
            runnable.run();
            return;
        }

        final CountDownLatch done = new CountDownLatch(1);
        Platform.runLater(() -> {
            try {
                runnable.run();
            } finally {
                done.countDown();
            }
        });

        try {
            done.await();
        } catch (final InterruptedException ex) {
            logger.log(Level.WARNING, "Interrupted while waiting for code on UI thread to finish executing", ex);
        }
    }
}
