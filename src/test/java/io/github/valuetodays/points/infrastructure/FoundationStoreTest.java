package io.github.valuetodays.points.infrastructure;

import io.github.valuetodays.points.application.port.FoundationStore;
import io.github.valuetodays.points.application.port.StorageException;
import io.github.valuetodays.points.domain.*;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class FoundationStoreTest {
    @TempDir Path temp;
    private final OwnerRef owner = new OwnerRef("external", "o1");
    private final SourceRef source = new SourceRef("external", "event", "r1");

    @Test void reopensExactMetadataAndKeepsDistinctBatches() {
        Path file = temp.resolve("foundation.db");
        FoundationStore store = new SqliteFoundationStore(file);
        var a = new PointsAccount("a", owner, 2);
        var b = new PointsAccount("b", owner, 2);
        store.insertAccount(a);
        store.insertAccount(b);
        var batch1 = a.defineBatch("batch1", "paid", source, new Quantity(Long.MAX_VALUE - 5, 2));
        var batch2 = a.defineBatch("batch2", "gift", source, new Quantity(5, 2));
        store.insertOriginalBatch(batch1);
        store.insertOriginalBatch(batch2);
        FoundationStore reopened = new SqliteFoundationStore(file);
        assertEquals(a, reopened.findAccount("a").orElseThrow());
        assertEquals(b, reopened.findAccount("b").orElseThrow());
        assertEquals(batch1, reopened.findBatch("batch1").orElseThrow());
        assertEquals(batch2, reopened.findBatch("batch2").orElseThrow());
        assertTrue(reopened.findAccount("missing").isEmpty());
        assertTrue(reopened.findBatch("missing").isEmpty());
    }

    @Test void rejectsDuplicateIdentifiersAndPreservesExistingRows() {
        FoundationStore store = new SqliteFoundationStore(temp.resolve("duplicates.db"));
        var a = new PointsAccount("a", owner, 2);
        store.insertAccount(a);
        assertThrows(StorageException.class, () -> store.insertAccount(new PointsAccount("a", owner, 1)));
        var batch = a.defineBatch("batch", "gift", source, new Quantity(10, 2));
        store.insertOriginalBatch(batch);
        assertThrows(StorageException.class, () -> store.insertOriginalBatch(a.defineBatch("batch", "paid", source, new Quantity(20, 2))));
        assertEquals(a, store.findAccount("a").orElseThrow());
        assertEquals(batch, store.findBatch("batch").orElseThrow());
    }

    @Test void rejectsOrphanAndMismatchedScale() {
        FoundationStore store = new SqliteFoundationStore(temp.resolve("constraints.db"));
        store.insertAccount(new PointsAccount("a", owner, 2));
        assertThrows(StorageException.class, () -> store.insertOriginalBatch(new AssetBatch("orphan", "missing", "gift", source, new Quantity(1, 2))));
        assertThrows(StorageException.class, () -> store.insertOriginalBatch(new AssetBatch("wrong", "a", "gift", source, new Quantity(1, 1))));
        assertTrue(store.findBatch("orphan").isEmpty());
        assertTrue(store.findBatch("wrong").isEmpty());
    }
}
