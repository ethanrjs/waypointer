package com.babbur.waypointer.catalog;

import com.babbur.waypointer.Waypointer;
import com.babbur.waypointer.core.CatalogRouteProvenance;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

public final class CatalogPublicationRegistry {
    private static final int SCHEMA = 1;
    /** Room for {@link #MAX_RECORDS} records with full-length descriptions in any script. */
    private static final int MAX_FILE_BYTES = 8 * 1024 * 1024;
    private static final int MAX_RECORDS = 4096;
    private static final int MAX_TITLE_CODE_POINTS = 80;
    private static final Object IO_LOCK = new Object();
    private static final Set<String> REPORTED_SKIPS = ConcurrentHashMap.newKeySet();

    private final Path file;

    public CatalogPublicationRegistry(Path file) {
        this.file = file.toAbsolutePath().normalize();
    }

    public static CatalogPublicationRegistry defaultLocation() {
        return new CatalogPublicationRegistry(FabricLoader.getInstance().getConfigDir()
                .resolve(Waypointer.MOD_ID)
                .resolve("publisher")
                .resolve("publications.json"));
    }

    public static CatalogPublicationRegistry nextToIdentity(
            PublisherIdentityStore identityStore) {
        Path parent = identityStore.file().getParent();
        if (parent == null) {
            throw new IllegalArgumentException("Publisher identity path has no parent");
        }
        return new CatalogPublicationRegistry(parent.resolve("publications.json"));
    }

    public Path file() {
        return file;
    }

    public List<CatalogPublication> list() {
        synchronized (IO_LOCK) {
            return readRecords();
        }
    }

    public List<CatalogPublication> listForPublisher(String publisherId) {
        requirePublisherId(publisherId);
        return list().stream()
                .filter(record -> record.publisherId().equals(publisherId))
                .toList();
    }

    public CatalogPublication recordSuccessfulPublish(
            CatalogPublishReceipt receipt,
            String apiRoot,
            Instant recordedAt) {
        CatalogPublication record = recordFromReceipt(receipt, apiRoot, recordedAt);
        return change(() -> {
            List<CatalogPublication> records = new ArrayList<>(readRecords());
            records.removeIf(existing -> existing.routeId().equals(record.routeId()));
            records.addFirst(record);
            dropOldest(records, records.size());
            writeRecords(records);
            return record;
        });
    }

    public CatalogPublication recordUpdate(
            String routeId, String publisherId, CatalogRouteSummary route, String payloadSha256) {
        return recordUpdate(routeId, List.of(requirePublisherId(publisherId)), route, payloadSha256);
    }

    /**
     * Applies a confirmed update to the record filed under any of {@code publisherIds}. The record
     * takes the route's current publisher and author, so a record from before the Minecraft link
     * moves to the account here too.
     */
    public CatalogPublication recordUpdate(
            String routeId, Collection<String> publisherIds, CatalogRouteSummary route, String payloadSha256) {
        requireRouteId(routeId);
        for (String publisherId : publisherIds) requirePublisherId(publisherId);
        if (route == null) throw new IllegalArgumentException("Route summary is required");
        if (!routeId.equals(route.id())) {
            throw new IllegalArgumentException("The catalog response names a different route");
        }
        String title = requireTitle(route.title());
        String zoneId = requireMatch(route.zoneId(), "zone ID", CatalogIds.ZONE_ID);
        CatalogPublishRequest.Visibility visibility = requireVisibility(route);
        return change(() -> {
            List<CatalogPublication> records = new ArrayList<>(readRecords());
            for (int index = 0; index < records.size(); index++) {
                CatalogPublication existing = records.get(index);
                if (!existing.routeId().equals(routeId)
                        || !publisherIds.contains(existing.publisherId())) continue;
                String owner = CatalogIds.publisherId(route.publisherId())
                        ? route.publisherId() : existing.publisherId();
                CatalogPublication updated = new CatalogPublication(
                        existing.routeId(), owner,
                        !PublisherNamePolicy.valid(route.authorName())
                                ? existing.publisherName() : route.authorName(),
                        title, route.description() == null ? "" : route.description(),
                        visibility, zoneId, route.version(), route.codecVersion(),
                        existing.serverCreatedAt(), existing.sharePath(), existing.apiRoot(),
                        payloadSha256 == null ? existing.payloadSha256() : payloadSha256,
                        existing.recordedAt());
                records.set(index, updated);
                writeRecords(records);
                return updated;
            }
            return null;
        });
    }

    public boolean remove(String routeId, String publisherId) {
        return remove(routeId, List.of(requirePublisherId(publisherId)));
    }

    public boolean remove(String routeId, Collection<String> publisherIds) {
        requireRouteId(routeId);
        for (String publisherId : publisherIds) requirePublisherId(publisherId);
        return change(() -> {
            List<CatalogPublication> records = new ArrayList<>(readRecords());
            boolean removed = records.removeIf(record -> record.routeId().equals(routeId)
                    && publisherIds.contains(record.publisherId()));
            if (removed) writeRecords(records);
            return removed;
        });
    }

    /**
     * Folds the catalog's list of the linked account's routes into the records (see
     * {@link AccountRouteReconciler}); routes published from other computers are added.
     *
     * @return how many records changed or were added
     */
    public int reconcileAccountRoutes(String devicePublisherId, String accountPublisherId,
                                      String publisherName, List<CatalogRouteSummary> routes,
                                      String apiRoot, Instant now) {
        requirePublisherId(devicePublisherId);
        requirePublisherId(accountPublisherId);
        String normalizedApiRoot = CatalogRouteProvenance.normalizeApiRoot(apiRoot);
        return change(() -> {
            List<CatalogPublication> known = readRecords();
            AccountRouteReconciler.Result result = AccountRouteReconciler.reconcile(known,
                    devicePublisherId, accountPublisherId, publisherName, routes, normalizedApiRoot, now);
            if (result.changed() > 0) {
                List<CatalogPublication> records = new ArrayList<>(result.records());
                // Routes the catalog just listed are appended after the known records.
                dropOldest(records, known.size());
                writeRecords(records);
            }
            return result.changed();
        });
    }

    /**
     * Brings the records in line with a Minecraft account link, the way the catalog moved the
     * routes: this device's own records go to {@code deviceRoutesOwner} (the account linked
     * first), and the linked account's records take its current author name. Records of other
     * accounts are left alone so they come back when that account is active again.
     *
     * @return how many records changed
     */
    public int adoptAccount(String devicePublisherId, String deviceRoutesOwner,
                            String accountPublisherId, String publisherName) {
        requirePublisherId(devicePublisherId);
        requirePublisherId(deviceRoutesOwner);
        requirePublisherId(accountPublisherId);
        PublisherNamePolicy.requireValid(publisherName);
        return change(() -> {
            List<CatalogPublication> records = new ArrayList<>(readRecords());
            int changed = 0;
            for (int index = 0; index < records.size(); index++) {
                CatalogPublication record = records.get(index);
                String owner = record.publisherId().equals(devicePublisherId)
                        && !devicePublisherId.equals(deviceRoutesOwner)
                        ? deviceRoutesOwner : record.publisherId();
                String name = owner.equals(accountPublisherId) ? publisherName : record.publisherName();
                if (owner.equals(record.publisherId()) && name.equals(record.publisherName())) continue;
                records.set(index, new CatalogPublication(record.routeId(), owner, name, record.title(),
                        record.description(), record.visibility(), record.zoneId(), record.version(),
                        record.codecVersion(), record.serverCreatedAt(), record.sharePath(),
                        record.apiRoot(), record.payloadSha256(), record.recordedAt()));
                changed++;
            }
            if (changed > 0) writeRecords(records);
            return changed;
        });
    }

    /**
     * Reads, changes and saves the records as one step, for this game and for any other instance
     * using the same file: without the shared lock two instances would each save over the other.
     */
    private <T> T change(CatalogFileLock.Action<T> action) {
        synchronized (IO_LOCK) {
            Path parent = file.getParent();
            if (parent == null) throw new CatalogStorageException("Registry path has no parent");
            try {
                Files.createDirectories(parent);
                return CatalogFileLock.with(parent.resolve("publications.lock"), action);
            } catch (IOException failure) {
                throw new CatalogStorageException("Could not lock published route records", failure);
            }
        }
    }

    private static CatalogPublication recordFromReceipt(
            CatalogPublishReceipt receipt,
            String apiRoot,
            Instant recordedAt) {
        if (receipt == null || recordedAt == null) {
            throw new IllegalArgumentException("Publication provenance is required");
        }
        CatalogRouteSummary route = receipt.result().route();
        requireRouteId(route.id());
        requirePublisherId(route.publisherId());
        PublisherNamePolicy.requireValid(route.authorName());
        String title = requireTitle(route.title());
        String zoneId = requireMatch(route.zoneId(), "zone ID", CatalogIds.ZONE_ID);
        CatalogPublishRequest.Visibility visibility = requireVisibility(route);
        String normalizedApiRoot = CatalogRouteProvenance.normalizeApiRoot(apiRoot);
        String sharePath = "/r/" + route.id();
        String serverCreatedAt = route.createdAt() == null ? "" : route.createdAt();
        String description = receipt.request() == null
                || receipt.request().description() == null
                ? "" : receipt.request().description();
        return new CatalogPublication(
                route.id(), route.publisherId(), route.authorName(), title,
                description, visibility, zoneId, route.version(), route.codecVersion(),
                serverCreatedAt, sharePath, normalizedApiRoot,
                receipt.payloadSha256(), recordedAt);
    }

    /**
     * Keeps the list within {@link #MAX_RECORDS}. The first {@code known} entries are in the order
     * {@link #readRecords} returns them, newest first, so the oldest of those go before anything
     * added after them.
     */
    private static void dropOldest(List<CatalogPublication> records, int known) {
        int excess = records.size() - MAX_RECORDS;
        if (excess <= 0) return;
        int fromKnown = Math.min(excess, known);
        records.subList(known - fromKnown, known).clear();
        if (records.size() > MAX_RECORDS) records.subList(MAX_RECORDS, records.size()).clear();
        Waypointer.LOGGER.warn("Dropped the {} oldest published route records to stay within {}",
                excess, MAX_RECORDS);
    }

    /**
     * The records, newest first. One unreadable record is skipped, not the file; a file that is
     * not a registry at all is moved aside (the catalog's list for the account brings most of it
     * back) and reading starts over empty. Only a registry from a newer Waypointer is left in
     * place, and then writes fail rather than replace it.
     */
    private List<CatalogPublication> readRecords() {
        if (!Files.exists(file, LinkOption.NOFOLLOW_LINKS)) return List.of();
        rejectUnsafeFile();
        String text;
        try {
            if (Files.size(file) > MAX_FILE_BYTES) {
                quarantine("larger than " + MAX_FILE_BYTES + " bytes");
                return List.of();
            }
            text = Files.readString(file);
        } catch (IOException unreadable) {
            throw new CatalogStorageException("Could not read published route records", unreadable);
        }
        JsonArray array;
        try {
            JsonObject root = JsonParser.parseString(text).getAsJsonObject();
            int schema = root.get("schema").getAsInt();
            if (schema > SCHEMA) {
                throw new CatalogStorageException("Published route records were saved by a newer "
                        + "Waypointer; update Waypointer to change them");
            }
            if (schema != SCHEMA) throw new IllegalStateException("unknown registry schema " + schema);
            array = root.getAsJsonArray("publications");
            if (array == null) throw new IllegalStateException("no publications");
        } catch (CatalogStorageException newer) {
            throw newer;
        } catch (RuntimeException malformed) {
            quarantine(malformed.toString());
            return List.of();
        }
        Map<String, CatalogPublication> unique = new LinkedHashMap<>();
        int skipped = 0;
        for (JsonElement element : array) {
            CatalogPublication record;
            try {
                record = parseRecord(element);
            } catch (RuntimeException unreadable) {
                skipped++;
                continue;
            }
            if (unique.putIfAbsent(record.routeId(), record) != null) skipped++;
        }
        if (skipped > 0 && REPORTED_SKIPS.add(file + "#" + skipped)) {
            Waypointer.LOGGER.warn("Skipped {} unreadable or duplicate published route records in {}",
                    skipped, file);
        }
        return unique.values().stream()
                .sorted(Comparator.comparing(CatalogPublication::recordedAt).reversed())
                .limit(MAX_RECORDS)
                .toList();
    }

    /** Moves an unreadable registry aside, keeping it for anyone who wants to recover it by hand. */
    private void quarantine(String reason) {
        Path aside = file.resolveSibling(file.getFileName() + ".invalid");
        try {
            Files.move(file, aside, StandardCopyOption.REPLACE_EXISTING);
            Waypointer.LOGGER.warn("Moved unreadable published route records to {} ({})", aside, reason);
        } catch (IOException failure) {
            throw new CatalogStorageException("Published route records are unreadable and could not "
                    + "be moved aside", failure);
        }
    }

    private static CatalogPublication parseRecord(JsonElement element) {
        if (!element.isJsonObject()) throw invalidRecord();
        JsonObject object = element.getAsJsonObject();
        String routeId = requireRouteId(string(object, "routeId"));
        String publisherId = requirePublisherId(string(object, "publisherId"));
        String publisherName = PublisherNamePolicy.requireValid(string(object, "publisherName"));
        String title = requireTitle(string(object, "title"));
        CatalogPublishRequest.Visibility visibility =
                CatalogPublishRequest.Visibility.valueOf(string(object, "visibility"));
        String zoneId = requireMatch(string(object, "zoneId"), "zone ID", CatalogIds.ZONE_ID);
        int version = positiveInt(object, "version");
        int codecVersion = positiveInt(object, "codecVersion");
        String serverCreatedAt = optionalString(object, "serverCreatedAt");
        if (!serverCreatedAt.isEmpty()) Instant.parse(serverCreatedAt);
        String sharePath = string(object, "sharePath");
        if (!sharePath.equals("/r/" + routeId)) throw invalidRecord();
        String apiRoot = CatalogRouteProvenance.normalizeApiRoot(string(object, "apiRoot"));
        // Empty for a route published from another computer: there is no local payload to hash.
        String payloadSha256 = optionalString(object, "payloadSha256");
        if (!payloadSha256.isEmpty()) requireMatch(payloadSha256, "payload hash", CatalogIds.PAYLOAD_HASH);
        Instant recordedAt = Instant.parse(string(object, "recordedAt"));
        String description = optionalString(object, "description");
        return new CatalogPublication(
                routeId, publisherId, publisherName, title, description,
                visibility, zoneId, version, codecVersion, serverCreatedAt,
                sharePath, apiRoot, payloadSha256, recordedAt);
    }

    private void writeRecords(List<CatalogPublication> records) {
        Path parent = file.getParent();
        if (parent == null) throw new CatalogStorageException("Registry path has no parent");
        try {
            Files.createDirectories(parent);
            if (Files.isSymbolicLink(file)) throw unsafeFile();
            JsonObject root = new JsonObject();
            root.addProperty("schema", SCHEMA);
            JsonArray array = new JsonArray();
            for (CatalogPublication record : records) array.add(serialize(record));
            root.add("publications", array);
            byte[] json = (root + System.lineSeparator()).getBytes(
                    StandardCharsets.UTF_8);
            if (json.length > MAX_FILE_BYTES) {
                throw new CatalogStorageException("Published route records are too large to save");
            }
            CatalogAtomicFile.replace(file, json, "publications-");
        } catch (IOException failure) {
            throw new CatalogStorageException("Could not save published route records", failure);
        }
    }

    private static JsonObject serialize(CatalogPublication record) {
        JsonObject object = new JsonObject();
        object.addProperty("routeId", record.routeId());
        object.addProperty("publisherId", record.publisherId());
        object.addProperty("publisherName", record.publisherName());
        object.addProperty("title", record.title());
        object.addProperty("description", record.description());
        object.addProperty("visibility", record.visibility().name());
        object.addProperty("zoneId", record.zoneId());
        object.addProperty("version", record.version());
        object.addProperty("codecVersion", record.codecVersion());
        object.addProperty("serverCreatedAt", record.serverCreatedAt());
        object.addProperty("sharePath", record.sharePath());
        object.addProperty("apiRoot", record.apiRoot());
        object.addProperty("payloadSha256", record.payloadSha256());
        object.addProperty("recordedAt", record.recordedAt().toString());
        return object;
    }

    private void rejectUnsafeFile() {
        if (Files.isSymbolicLink(file)
                || !Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) {
            throw unsafeFile();
        }
    }

    private static String string(JsonObject object, String key) {
        if (!object.has(key) || !object.get(key).isJsonPrimitive()
                || !object.get(key).getAsJsonPrimitive().isString()) {
            throw invalidRecord();
        }
        return object.get(key).getAsString();
    }

    private static String optionalString(JsonObject object, String key) {
        return object.has(key) ? string(object, key) : "";
    }

    private static int positiveInt(JsonObject object, String key) {
        int value = object.get(key).getAsInt();
        if (value <= 0) throw invalidRecord();
        return value;
    }

    private static String requireRouteId(String value) {
        return requireMatch(value, "route ID", CatalogIds.ROUTE_ID);
    }

    private static String requirePublisherId(String value) {
        return requireMatch(value, "publisher ID", CatalogIds.PUBLISHER_ID);
    }

    private static String requireTitle(String value) {
        return requireCodePoints(value, "title", 1, MAX_TITLE_CODE_POINTS);
    }

    private static CatalogPublishRequest.Visibility requireVisibility(CatalogRouteSummary route) {
        CatalogPublishRequest.Visibility visibility = route.visibility();
        if (visibility == null) throw new IllegalArgumentException("Invalid route visibility");
        return visibility;
    }

    private static String requireMatch(String value, String name, Pattern pattern) {
        if (value == null || !pattern.matcher(value).matches()) {
            throw new IllegalArgumentException("Invalid " + name);
        }
        return value;
    }

    private static String requireCodePoints(
            String value, String name, int minimum, int maximum) {
        if (value == null) throw new IllegalArgumentException("Invalid " + name);
        int length = value.codePointCount(0, value.length());
        if (length < minimum || length > maximum) {
            throw new IllegalArgumentException("Invalid " + name);
        }
        return value;
    }

    private static IllegalArgumentException invalidRecord() {
        return new IllegalArgumentException("Invalid published route record");
    }

    private CatalogStorageException unsafeFile() {
        return new CatalogStorageException("Published route records at " + file
                + " are not a regular file");
    }
}
