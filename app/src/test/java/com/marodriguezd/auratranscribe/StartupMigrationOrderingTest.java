package com.marodriguezd.auratranscribe;

import org.junit.Test;

import java.io.IOException;

import static org.junit.Assert.assertTrue;

/**
 * The legacy credential migration must finish before any component can read the
 * settings it rewrites. It is synchronous inside {@code App.onCreate} for that
 * reason, and moving it into the bootstrap thread silently breaks first-run
 * upgrades, which no behavioural unit test can observe without a device.
 */
public class StartupMigrationOrderingTest {

    @Test
    public void migrationRunsSynchronouslyBeforeTheBootstrapThread() throws IOException {
        String app = RepoSource.read("app/src/main/java/com/marodriguezd/auratranscribe/App.kt");
        int onCreate = app.indexOf("override fun onCreate()");
        assertTrue("App.onCreate is missing", onCreate >= 0);

        String body = app.substring(onCreate);
        int migrate = body.indexOf("SettingsManager.migrateIfNeeded(this)");
        int bootstrap = body.indexOf("Thread(");
        assertTrue("App.onCreate must call SettingsManager.migrateIfNeeded", migrate >= 0);
        assertTrue("App.onCreate must start its bootstrap work on a background thread",
                bootstrap > migrate);
    }

    @Test
    public void migrationIsNotPostedToAnotherThread() throws IOException {
        String app = RepoSource.read("app/src/main/java/com/marodriguezd/auratranscribe/App.kt");
        int onCreate = app.indexOf("override fun onCreate()");
        String body = app.substring(onCreate, app.indexOf("\n    override fun", onCreate + 1));

        int migrate = body.indexOf("SettingsManager.migrateIfNeeded(this)");
        String beforeMigration = body.substring(0, migrate);
        assertTrue("the migration must not be deferred with post()",
                !beforeMigration.contains("post(") && !beforeMigration.contains("post {"));
        assertTrue("the migration must not be deferred to an executor",
                !beforeMigration.contains("execute(") && !beforeMigration.contains("execute {"));
    }
}
