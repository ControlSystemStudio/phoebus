/*
 * Copyright (C) 2020 European Spallation Source ERIC.
 *
 *  This program is free software; you can redistribute it and/or
 *  modify it under the terms of the GNU General Public License
 *  as published by the Free Software Foundation; either version 2
 *  of the License, or (at your option) any later version.
 *
 *  This program is distributed in the hope that it will be useful,
 *  but WITHOUT ANY WARRANTY; without even the implied warranty of
 *  MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 *  GNU General Public License for more details.
 *
 *  You should have received a copy of the GNU General Public License
 *  along with this program; if not, write to the Free Software
 *  Foundation, Inc., 59 Temple Place - Suite 330, Boston, MA  02111-1307, USA.
 */

package org.phoebus.applications.saveandrestore.ui;

import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.module.SimpleModule;
import org.epics.vtype.VType;
import org.phoebus.applications.saveandrestore.client.Preferences;
import org.phoebus.applications.saveandrestore.client.SaveAndRestoreClient;
import org.phoebus.applications.saveandrestore.client.SaveAndRestoreClientImpl;
import org.phoebus.applications.saveandrestore.model.CompositeSnapshot;
import org.phoebus.applications.saveandrestore.model.ConfigPv;
import org.phoebus.applications.saveandrestore.model.Configuration;
import org.phoebus.applications.saveandrestore.model.ConfigurationData;
import org.phoebus.applications.saveandrestore.model.Node;
import org.phoebus.applications.saveandrestore.model.NodeType;
import org.phoebus.applications.saveandrestore.model.RestoreResult;
import org.phoebus.applications.saveandrestore.model.Snapshot;
import org.phoebus.applications.saveandrestore.model.SnapshotData;
import org.phoebus.applications.saveandrestore.model.SnapshotItem;
import org.phoebus.applications.saveandrestore.model.Tag;
import org.phoebus.applications.saveandrestore.model.TagData;
import org.phoebus.applications.saveandrestore.model.search.Filter;
import org.phoebus.applications.saveandrestore.model.search.SearchResult;
import org.phoebus.applications.saveandrestore.model.websocket.SaveAndRestoreWebSocketMessageDeserializer;
import org.phoebus.applications.saveandrestore.model.websocket.SaveAndRestoreWebSocketMessageHandler;
import org.phoebus.core.vtypes.VDisconnectedData;
import org.phoebus.core.websocket.common.Constants;
import org.phoebus.core.websocket.common.WebSocketMessage;
import org.phoebus.core.websocket.client.WebSocketMessageHandler;
import org.phoebus.core.websocket.client.WebSocketClientService;
import org.phoebus.pv.PV;
import org.phoebus.pv.PVPool;
import org.phoebus.saveandrestore.util.VNoData;
import org.phoebus.security.authorization.AuthenticationStatus;
import org.phoebus.util.time.TimestampFormats;

import javax.ws.rs.core.MultivaluedMap;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.stream.Collectors;

/**
 * Single to class providing an API to interact with the remote Save-and-Restore service. It also
 * manages web socket communication such that API clients may be notified when service dispatches
 * messages, e.g. when data has changed.
 */
public class SaveAndRestoreService implements WebSocketMessageHandler {

    private final ExecutorService executor;

    private static final Logger LOG = Logger.getLogger(SaveAndRestoreService.class.getName());

    private static SaveAndRestoreService instance;

    private final SaveAndRestoreClient saveAndRestoreClient;
    private final WebSocketClientService webSocketClientService;
    private final List<SaveAndRestoreWebSocketMessageHandler> saveAndRestoreWebSocketMessageHandlers =
            Collections.synchronizedList(new ArrayList<>());
    private final ObjectMapper objectMapper;

    private SaveAndRestoreService() {
        saveAndRestoreClient = new SaveAndRestoreClientImpl();
        String webSocketConnectUrl = Preferences.jmasarServiceUrl.trim().toLowerCase().startsWith("https://") ?
                Preferences.jmasarServiceUrl.trim().replace("https", "wss") :
                Preferences.jmasarServiceUrl.trim().replace("http", "ws");
        webSocketConnectUrl += Constants.WEB_SOCKET;
        webSocketClientService = new WebSocketClientService(webSocketConnectUrl);
        webSocketClientService.addWebSocketMessageHandler(this);
        executor = new ThreadPoolExecutor(1, 1, 0L, TimeUnit.SECONDS, new LinkedBlockingQueue<>());
        SimpleModule simpleModule = new SimpleModule();
        simpleModule.addDeserializer(WebSocketMessage.class, new SaveAndRestoreWebSocketMessageDeserializer(WebSocketMessage.class));
        objectMapper = JsonMapper.builder().addModule(simpleModule).build();
    }

    public static SaveAndRestoreService getInstance() {
        if (instance == null) {
            instance = new SaveAndRestoreService();
        }
        return instance;
    }

    public Node getRootNode() {
        Future<Node> future = executor.submit(saveAndRestoreClient::getRoot);
        try {
            return future.get();
        } catch (Exception ie) {
            LOG.log(Level.SEVERE, "Unable to retrieve root node, cause: " + ie.getMessage());
        }
        return null;
    }

    public Node getNode(String uniqueNodeId) {
        Future<Node> future = executor.submit(() -> saveAndRestoreClient.getNode(uniqueNodeId));
        try {
            return future.get();
        } catch (Exception ie) {
            LOG.log(Level.SEVERE, "Unable to retrieve node " + uniqueNodeId + ", cause: " + ie.getMessage());
        }
        return null;
    }

    public List<Node> getChildNodes(Node node) {
        Future<List<Node>> future = executor.submit(() -> saveAndRestoreClient.getChildNodes(node.getUniqueId()));
        try {
            return future.get();
        } catch (Exception ie) {
            LOG.log(Level.SEVERE, "Unable to retrieve child nodes of node " + node.getUniqueId() + ", cause: " + ie.getMessage());
        }
        return null;
    }

    public Node updateNode(Node nodeToUpdate, boolean customTimeForMigration) throws Exception {
        Future<Node> future = executor.submit(() -> saveAndRestoreClient.updateNode(nodeToUpdate, customTimeForMigration));
        return future.get();
    }

    public Node createNode(String parentNodeId, Node newTreeNode) throws Exception {
        return executor.submit(() -> saveAndRestoreClient.createNewNode(parentNodeId, newTreeNode)).get();
    }

    public void deleteNodes(List<String> nodeIds) throws Exception {
        executor.submit(() -> saveAndRestoreClient.deleteNodes(nodeIds)).get();
    }

    public String getServiceIdentifier() {
        return saveAndRestoreClient.getServiceUrl();
    }

    public Node getParentNode(String uniqueNodeId) throws Exception {
        Future<Node> future = executor.submit(() -> saveAndRestoreClient.getParentNode(uniqueNodeId));
        return future.get();
    }

    public Configuration createConfiguration(final Node parentNode, final Configuration configuration) throws Exception {
        Future<Configuration> future = executor.submit(() -> saveAndRestoreClient.createConfiguration(parentNode.getUniqueId(), configuration));
        return future.get();
    }

    public Configuration updateConfiguration(Configuration configuration) throws Exception {
        Future<Configuration> future = executor.submit(() -> saveAndRestoreClient.updateConfiguration(configuration));
        return future.get();
    }

    public List<Tag> getAllTags() throws Exception {
        Future<List<Tag>> future = executor.submit(saveAndRestoreClient::getAllTags);
        return future.get();
    }

    /**
     * Moves the <code>sourceNode</code> to the <code>targetNode</code>. The target {@link Node} may not contain
     * any {@link Node} of same name and type as the source {@link Node}.
     * <p>
     * Once the move completes successfully in the remote service, this method will update both the source node's parent
     * and the target node. This is needed in order to keep the view updated with the changes performed.
     *
     * @param sourceNodes A list of {@link Node}s of type {@link NodeType#FOLDER} or {@link NodeType#CONFIGURATION}.
     * @param targetNode  A {@link Node} of type {@link NodeType#FOLDER}.
     * @return The target {@link Node} containing the source {@link Node} along with any other {@link Node}s
     * @throws Exception if move operation fails.
     */
    public Node moveNodes(List<Node> sourceNodes, Node targetNode) throws Exception {
        // Map list of nodes to list of unique ids
        List<String> sourceNodeIds = sourceNodes.stream().map(Node::getUniqueId).collect(Collectors.toList());
        Future<Node> future = executor.submit(() -> saveAndRestoreClient.moveNodes(sourceNodeIds, targetNode.getUniqueId()));
        return future.get();
    }

    public Node copyNodes(List<String> sourceNodes, String targetNode) throws Exception {
        // Map list of nodes to list of unique ids
        Future<Node> future = executor.submit(() -> saveAndRestoreClient.copyNodes(sourceNodes, targetNode));
        return future.get();
    }

    public ConfigurationData getConfiguration(String nodeId) {
        Future<ConfigurationData> future = executor.submit(() -> saveAndRestoreClient.getConfigurationData(nodeId));
        try {
            return future.get();
        } catch (Exception e) {
            // Configuration might not exist yet
            return null;
        }
    }

    public SnapshotData getSnapshot(String nodeId) {
        Future<SnapshotData> future = executor.submit(() -> saveAndRestoreClient.getSnapshotData(nodeId));
        try {
            return future.get();
        } catch (Exception e) {
            // SnapshotData might not exist yet
            return null;
        }
    }

    public Snapshot saveSnapshot(Node configurationNode, Snapshot snapshot) throws Exception {
        // Some beautifying is needed to ensure successful serialization.
        List<SnapshotItem> beautifiedItems = snapshot.getSnapshotData().getSnapshotItems().stream().map(snapshotItem -> {
            if (snapshotItem.getValue() instanceof VNoData || snapshotItem.getValue() instanceof VDisconnectedData) {
                snapshotItem.setValue(null);
            }
            if (snapshotItem.getReadbackValue() instanceof VNoData || snapshotItem.getReadbackValue() instanceof VDisconnectedData) {
                snapshotItem.setReadbackValue(null);
            }
            return snapshotItem;
        }).collect(Collectors.toList());
        snapshot.getSnapshotData().setSnapshotItems(beautifiedItems);
        Future<Snapshot> future = executor.submit(() -> {
            if (snapshot.getSnapshotNode().getUniqueId() == null) {
                return saveAndRestoreClient.createSnapshot(configurationNode.getUniqueId(), snapshot);
            } else {
                return saveAndRestoreClient.updateSnapshot(snapshot);
            }
        });
        return future.get();
    }

    public List<Node> getCompositeSnapshotNodes(String compositeSnapshotNodeUniqueId) throws Exception {
        Future<List<Node>> future =
                executor.submit(() -> saveAndRestoreClient.getCompositeSnapshotReferencedNodes(compositeSnapshotNodeUniqueId));
        return future.get();
    }

    public List<SnapshotItem> getCompositeSnapshotItems(String compositeSnapshotNodeUniqueId) throws Exception {
        Future<List<SnapshotItem>> future =
                executor.submit(() -> saveAndRestoreClient.getCompositeSnapshotItems(compositeSnapshotNodeUniqueId));
        return future.get();
    }

    public CompositeSnapshot saveCompositeSnapshot(Node parentNode, CompositeSnapshot compositeSnapshot) throws Exception {
        Future<CompositeSnapshot> future =
                executor.submit(() -> saveAndRestoreClient.createCompositeSnapshot(parentNode.getUniqueId(), compositeSnapshot));
        return future.get();
    }

    public CompositeSnapshot updateCompositeSnapshot(final CompositeSnapshot compositeSnapshot) throws Exception {
        Future<CompositeSnapshot> future = executor.submit(() -> saveAndRestoreClient.updateCompositeSnapshot(compositeSnapshot));
        return future.get();
    }

    /**
     * Utility for the purpose of checking whether a set of snapshots contain duplicate PV names.
     * The input snapshot ids may refer to {@link Node}s of types {@link org.phoebus.applications.saveandrestore.model.NodeType#SNAPSHOT}
     * and {@link org.phoebus.applications.saveandrestore.model.NodeType#COMPOSITE_SNAPSHOT}
     *
     * @param snapshotNodeIds List of {@link Node} ids corresponding to {@link Node}s of types {@link org.phoebus.applications.saveandrestore.model.NodeType#SNAPSHOT}
     *                        and {@link org.phoebus.applications.saveandrestore.model.NodeType#COMPOSITE_SNAPSHOT}
     * @return A list of PV names that occur more than once across the list of {@link Node}s corresponding
     * to the input. Empty if no duplicates are found.
     */
    public List<String> checkCompositeSnapshotConsistency(List<String> snapshotNodeIds) {
        return saveAndRestoreClient.checkCompositeSnapshotConsistency(snapshotNodeIds);
    }

    /**
     * Search for {@link Node}s based on the specified search parameters.
     *
     * @param searchParams {@link MultivaluedMap} holding search parameters.
     * @return A {@link SearchResult} with potentially empty list of matching {@link Node}s
     */
    public SearchResult search(MultivaluedMap<String, String> searchParams) throws Exception {
        return saveAndRestoreClient.search(searchParams);
    }

    /**
     * Save a new or updated {@link Filter}
     *
     * @param filter The {@link Filter} to save
     * @return The saved {@link Filter}
     */
    public Filter saveFilter(Filter filter) throws Exception {
        Future<Filter> future =
                executor.submit(() -> saveAndRestoreClient.saveFilter(filter));
        return future.get();
    }

    /**
     * @return All persisted {@link Filter}s.
     */
    public List<Filter> getAllFilters() throws Exception {
        Future<List<Filter>> future =
                executor.submit(saveAndRestoreClient::getAllFilters);
        return future.get();
    }

    /**
     * Deletes a {@link Filter} based on its name.
     *
     * @param filter The filter to be deleted.
     */
    public void deleteFilter(final Filter filter) throws Exception {
        executor.submit(() -> saveAndRestoreClient.deleteFilter(filter.getName())).get();
    }

    /**
     * Adds a tag to a list of unique node ids, see {@link TagData}
     *
     * @param tagData see {@link TagData}
     * @return A list of updated {@link Node}s. This may contain fewer elements than the list of unique node ids
     * passed in the <code>tagData</code> parameter.
     */
    public List<Node> addTag(TagData tagData) throws Exception {
        Future<List<Node>> future =
                executor.submit(() -> saveAndRestoreClient.addTag(tagData));
        return future.get();
    }

    /**
     * Deletes a tag from a list of unique node ids, see {@link TagData}
     *
     * @param tagData see {@link TagData}
     * @return A list of updated {@link Node}s. This may contain fewer elements than the list of unique node ids
     * passed in the <code>tagData</code> parameter.
     */
    public List<Node> deleteTag(TagData tagData) throws Exception {
        Future<List<Node>> future =
                executor.submit(() -> saveAndRestoreClient.deleteTag(tagData));
        return future.get();
    }

    /**
     * Authenticate user, needed for all non-GET endpoints if service requires it. Note that
     * this is executed in a synchronous manner, i.e. an {@link ExecutorService} is not used.
     *
     * @param userName User's account name
     * @param password User's password
     * @return An {@link AuthenticationStatus} to indicate the outcome of the login attempt.
     */
    public AuthenticationStatus authenticate(String userName, String password) {
        return saveAndRestoreClient.authenticate(userName, password);
    }

    /**
     * Requests service to restore the specified {@link SnapshotItem}s
     *
     * @param snapshotItems A {@link List} of {@link SnapshotItem}s
     * @return A @{@link List} of {@link RestoreResult}s with information on potentially failed {@link SnapshotItem}s.
     */
    public List<RestoreResult> restore(List<SnapshotItem> snapshotItems) throws Exception {
        Future<List<RestoreResult>> future =
                executor.submit(() -> saveAndRestoreClient.restore(snapshotItems));
        return future.get();
    }

    /**
     * Requests service to restore the specified snapshot.
     *
     * @param snapshotNodeId Unique id of a snapshot
     * @return A @{@link List} of {@link RestoreResult}s with information on potentially failed {@link SnapshotItem}s.
     */
    public List<RestoreResult> restore(String snapshotNodeId) throws Exception {
        Future<List<RestoreResult>> future =
                executor.submit(() -> saveAndRestoreClient.restore(snapshotNodeId));
        return future.get();
    }

    /**
     * Requests service to take a snapshot, i.e. to read PVs as defined in a {@link Configuration}.
     * This should be called off the UI thread.
     *
     * @param configurationNodeId The unique id of the {@link Configuration} for which to take the snapshot
     * @return A {@link List} of {@link SnapshotItem}s carrying snapshot values read by the service.
     */
    public List<SnapshotItem> takeSnapshot(String configurationNodeId) throws Exception {
        Future<List<SnapshotItem>> future =
                executor.submit(() -> saveAndRestoreClient.takeSnapshot(configurationNodeId));
        return future.get();
    }

    /**
     * Retrieves PV values from an archiver for the PVs as defined in a {@link Configuration}.
     * This should be called off the UI thread.
     *
     * @param configurationNodeId The unique id of the {@link Configuration} for which to take the snapshot
     * @param time                If <code>null</code>, time is set to {@link Instant#now()}.
     * @return A {@link List} of {@link SnapshotItem}s carrying snapshot values read by the service or read
     * from an archiver.
     */
    public List<SnapshotItem> takeSnapshotFromArchiver(String configurationNodeId, Instant time) {
        if (time == null) {
            time = Instant.now();
        }
        ConfigurationData configNode = getConfiguration(configurationNodeId);
        List<ConfigPv> configPvList = configNode.getPvList();
        List<SnapshotItem> snapshotItems = new ArrayList<>();
        Instant _time = time;
        configPvList.forEach(configPv -> {
            SnapshotItem snapshotItem = new SnapshotItem();
            snapshotItem.setConfigPv(configPv);
            snapshotItem.setValue(readFromArchiver(configPv.getPvName(), _time));
            if (configPv.getReadbackPvName() != null) {
                snapshotItem.setReadbackValue(readFromArchiver(configPv.getReadbackPvName(), _time));
            }
            snapshotItems.add(snapshotItem);
        });
        return snapshotItems;
    }

    /**
     * Reads the PV value from archiver.
     *
     * @param pvName Name of PV, scheme like for instance pva:// will be removed.
     * @param time   The point in time supplied in the archiver request
     * @return A {@link VType} value if archiver contains the wanted data, otherwise {@link VDisconnectedData}.
     */
    private VType readFromArchiver(String pvName, Instant time) {
        // Check if pv name is prefixed with a scheme, e.g. pva://, ca://...
        int indexSchemeSeparator = pvName.indexOf("://");
        if (indexSchemeSeparator > 0 && pvName.length() > indexSchemeSeparator) {
            pvName = pvName.substring(indexSchemeSeparator + 1);
        }
        // Prepend "archiver://"
        pvName = "archive://" + pvName + "(" + TimestampFormats.SECONDS_FORMAT.format(time) + ")";
        PV pv = null;
        VType pvValue = null;
        try {
            pv = PVPool.getPV(pvName);
            pvValue = pv.read();
        } catch (Exception e) {
            Logger.getLogger(SaveAndRestoreService.class.getName()).log(Level.WARNING, "Failed to read " + pvName, e);
        } finally {
            if (pv != null) {
                PVPool.releasePV(pv);
            }
        }
        return pvValue == null ? VDisconnectedData.INSTANCE : pvValue;
    }

    /**
     * Connects to the web socket
     */
    public void connectWebSocket() {
        webSocketClientService.connect();
    }

    /**
     * Registers a handler for {@link WebSocketMessage}s.
     *
     * @param saveAndRestoreWebSocketMessageHandler A {@link SaveAndRestoreWebSocketMessageHandler} instance.
     */
    public void addSaveAndRestoreWebSocketMessageHandler(SaveAndRestoreWebSocketMessageHandler saveAndRestoreWebSocketMessageHandler) {
        saveAndRestoreWebSocketMessageHandlers.add(saveAndRestoreWebSocketMessageHandler);
    }

    /**
     * Unregisters a handler for {@link WebSocketMessage}s
     *
     * @param saveAndRestoreWebSocketMessageHandler A {@link SaveAndRestoreWebSocketMessageHandler} instance.
     */
    public void removeSaveAndRestoreWebSocketMessageHandler(SaveAndRestoreWebSocketMessageHandler saveAndRestoreWebSocketMessageHandler) {
        saveAndRestoreWebSocketMessageHandlers.remove(saveAndRestoreWebSocketMessageHandler);
    }

    /**
     * @param callback A {@link Runnable} called when the web socket has been connected successfully.
     */
    public void setConnectCallback(Runnable callback) {
        webSocketClientService.setConnectCallback(callback);
    }

    /**
     * @param callback A {@link Runnable} called when the web socket has been disconnected for whatever reason,
     *                 e.g. remote service becomes unavailable.
     */
    public void setDisconnectCallback(Runnable callback) {
        webSocketClientService.setDisconnectCallback(callback);
    }

    /**
     * Closes the web socket
     */
    public void closeWebSocket() {
        webSocketClientService.removeWebSocketMessageHandler(this);
        webSocketClientService.shutdown();
    }

    /**
     * Handler for raw web socket messages.
     *
     * @param message A raw message as dispatched by the web socket peer.
     */
    @Override
    public void handleWebSocketMessage(String message) {
        try {
            WebSocketMessage webSocketMessage = objectMapper.readValue(message, new TypeReference<>() {
            });
            saveAndRestoreWebSocketMessageHandlers.forEach(h ->
                    h.handleSaveAndRestoreWebSocketMessage(webSocketMessage));
        } catch (Exception e) {
            LOG.log(Level.WARNING, "Failed to deserialize web socket message " + message, e);
        }
    }

    /**
     * @return An empty {@link Optional} if user is not yet authenticated, otherwise a value
     * indicating if user is authorized to call server side restore operations.
     */
    public Optional<Boolean> serverRestoreAuthorized(){
        return saveAndRestoreClient.serverRestoreAuthorized();
    }
}
