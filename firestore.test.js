const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_uid_123";
const BOB_UID = "bob_uid_456";

const [emulatorHost, emulatorPortStr] = (
  process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085"
).split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

before(async () => {
  const rules = fs.readFileSync("./firestore.rules", "utf8");
  testEnv = await initializeTestEnvironment({
    projectId: PROJECT_ID,
    firestore: {
      rules,
      host: emulatorHost,
      port: emulatorPort,
    },
  });
});

after(async () => {
  if (testEnv) {
    await testEnv.cleanup();
  }
});

beforeEach(async () => {
  if (testEnv) {
    await testEnv.clearFirestore();
  }
});

test("Unauthenticated users cannot read, list, or write short_links or verifications", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  await assertFails(unauthDb.collection("short_links").doc("sp1234").get());
  await assertFails(unauthDb.collection("short_links").get());
  await assertFails(
    unauthDb.collection("short_links").doc("sp1234").set({
      userId: ALICE_UID,
      shortCode: "sp1234",
      title: "Hack",
      targetUrl: "https://example.com",
      verifySteps: 4,
      unlockCount: 0,
      active: true,
      createdAt: new Date(Date.now() - 1000),
      updatedAt: new Date(Date.now() - 1000),
    })
  );
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).collection("verifications").get()
  );
});

test("Owner can check non-existent code, create, list with userId filter, update metadata, and delete short_links", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const created = new Date(Date.now() - 5000);

  // App checks whether a shortCode is already taken before calling set()
  const preCheck = await assertSucceeds(
    aliceDb.collection("short_links").doc("sp9k2m").get()
  );
  if (preCheck.exists) {
    throw new Error("Expected preCheck doc not to exist");
  }

  await assertSucceeds(
    aliceDb.collection("short_links").doc("sp9k2m").set({
      userId: ALICE_UID,
      shortCode: "sp9k2m",
      title: "My Drive File",
      targetUrl: "https://example.com/resource",
      verifySteps: 4,
      unlockCount: 0,
      active: true,
      createdAt: created,
      updatedAt: created,
    })
  );

  // Scoped query matches allow list rule
  await assertSucceeds(
    aliceDb.collection("short_links").where("userId", "==", ALICE_UID).get()
  );

  // Unfiltered list query is rejected
  await assertFails(aliceDb.collection("short_links").get());

  // Partial update of title/active succeeds
  await assertSucceeds(
    aliceDb.collection("short_links").doc("sp9k2m").update({
      title: "Updated Drive File",
      active: false,
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Owner can still get paused link
  await assertSucceeds(aliceDb.collection("short_links").doc("sp9k2m").get());

  // Owner can delete
  await assertSucceeds(aliceDb.collection("short_links").doc("sp9k2m").delete());
});

test("Cross-user isolation: non-owner can resolve active link & increment unlockCount by 1, but cannot list, edit, or delete", async () => {
  const created = new Date(Date.now() - 10000);
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const db = ctx.firestore();
    await db.collection("short_links").doc("spactive").set({
      userId: ALICE_UID,
      shortCode: "spactive",
      title: "Public Active Link",
      targetUrl: "https://example.com/target",
      verifySteps: 4,
      unlockCount: 0,
      active: true,
      createdAt: created,
      updatedAt: created,
    });
    await db.collection("short_links").doc("sppaused").set({
      userId: ALICE_UID,
      shortCode: "sppaused",
      title: "Paused Link",
      targetUrl: "https://example.com/paused",
      verifySteps: 4,
      unlockCount: 0,
      active: false,
      createdAt: created,
      updatedAt: created,
    });
  });

  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();

  // Bob can resolve active link by exact ID
  await assertSucceeds(bobDb.collection("short_links").doc("spactive").get());

  // Bob cannot get paused link
  await assertFails(bobDb.collection("short_links").doc("sppaused").get());

  // Bob cannot list Alice's links
  await assertFails(
    bobDb.collection("short_links").where("userId", "==", ALICE_UID).get()
  );

  // Bob can increment unlockCount by exactly +1 on active link
  await assertSucceeds(
    bobDb.collection("short_links").doc("spactive").update({
      unlockCount: 1,
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Bob cannot jump unlockCount by +5 or hijack targetUrl
  await assertFails(
    bobDb.collection("short_links").doc("spactive").update({
      unlockCount: 6,
      updatedAt: new Date(Date.now() - 500),
    })
  );
  await assertFails(
    bobDb.collection("short_links").doc("spactive").update({
      targetUrl: "https://evil.example.com",
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Bob cannot delete Alice's link
  await assertFails(bobDb.collection("short_links").doc("spactive").delete());
});

test("Validation & shadow update rejection on short_links", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const now = new Date(Date.now() - 1000);

  // Reject extra @DocumentId 'id' field
  await assertFails(
    aliceDb.collection("short_links").doc("spxyz1").set({
      id: "spxyz1",
      userId: ALICE_UID,
      shortCode: "spxyz1",
      title: "Bad Payload",
      targetUrl: "https://example.com",
      verifySteps: 4,
      unlockCount: 0,
      active: true,
      createdAt: now,
      updatedAt: now,
    })
  );

  // Reject non-http(s) URL
  await assertFails(
    aliceDb.collection("short_links").doc("spxyz2").set({
      userId: ALICE_UID,
      shortCode: "spxyz2",
      title: "Bad URL",
      targetUrl: "javascript:alert(1)",
      verifySteps: 4,
      unlockCount: 0,
      active: true,
      createdAt: now,
      updatedAt: now,
    })
  );

  // Reject future timestamp
  await assertFails(
    aliceDb.collection("short_links").doc("spxyz3").set({
      userId: ALICE_UID,
      shortCode: "spxyz3",
      title: "Future Time",
      targetUrl: "https://example.com",
      verifySteps: 4,
      unlockCount: 0,
      active: true,
      createdAt: new Date(Date.now() + 60000),
      updatedAt: now,
    })
  );
});

test("User verification history subcollection enforces owner isolation", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const now = new Date(Date.now() - 1000);

  await assertSucceeds(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("verifications")
      .doc("ver_1")
      .set({
        linkId: "sp9k2m",
        title: "Unlocked Link",
        targetUrl: "https://example.com/file",
        stepsCompleted: 4,
        adsWatched: 4,
        unlockedAt: now,
      })
  );

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("verifications").get()
  );

  // Updates are forbidden on immutable verification records
  await assertFails(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("verifications")
      .doc("ver_1")
      .update({ stepsCompleted: 1 })
  );

  // Cross-user read/write denied
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("verifications").get()
  );
  await assertFails(
    bobDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("verifications")
      .doc("ver_2")
      .set({
        linkId: "sp9k2m",
        title: "Spoof",
        targetUrl: "https://example.com",
        stepsCompleted: 4,
        adsWatched: 4,
        unlockedAt: now,
      })
  );
});
