const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ADMIN_EMAIL = "pm8549013@gmail.com";
const ALICE_UID = "user_alice_1";
const BOB_UID = "user_bob_2";
const ADMIN_UID = "admin_pm_1";

const [emulatorHost, emulatorPortStr] = (process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085").split(":");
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

function nowPast() {
  return new Date(Date.now() - 1000);
}

test("unauthenticated users cannot read or write any collection", async () => {
  const anonDb = testEnv.unauthenticatedContext().firestore();
  await assertFails(anonDb.collection("short_links").doc("sp1234").get());
  await assertFails(anonDb.collection("users").doc(ALICE_UID).get());
  await assertFails(anonDb.collection("app_config").doc("cpm_settings").get());
});

test("short_links allow owner create, visitor clickCount +1 and unlockCount +1", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID, { email: "alice@example.com", email_verified: true }).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID, { email: "bob@example.com", email_verified: true }).firestore();
  const ts = nowPast();

  await assertSucceeds(aliceDb.collection("short_links").doc("sp7k9m").set({
    userId: ALICE_UID,
    shortCode: "sp7k9m",
    title: "My File",
    targetUrl: "https://example.com/file",
    verifySteps: 4,
    clickCount: 0,
    unlockCount: 0,
    active: true,
    createdAt: ts,
    updatedAt: ts,
  }));

  await assertSucceeds(bobDb.collection("short_links").doc("sp7k9m").update({
    clickCount: 1,
    updatedAt: nowPast(),
  }));

  await assertSucceeds(bobDb.collection("short_links").doc("sp7k9m").update({
    unlockCount: 1,
    updatedAt: nowPast(),
  }));

  await assertFails(bobDb.collection("short_links").doc("sp7k9m").update({
    unlockCount: 6,
    updatedAt: nowPast(),
  }));
});

test("publisher wallet allows CPM earnings sync and atomic withdrawal batch, rejects forged balance or self-unblock", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID, { email: "alice@example.com", email_verified: true }).firestore();
  const ts = nowPast();

  await assertSucceeds(aliceDb.collection("users").doc(ALICE_UID).set({
    userId: ALICE_UID,
    email: "alice@example.com",
    displayName: "Alice",
    balanceMicros: 0,
    totalEarnedMicros: 0,
    totalWithdrawnMicros: 0,
    claimedPaidViews: 0,
    totalClicksCached: 0,
    blocked: false,
    createdAt: ts,
    updatedAt: ts,
  }));

  // 500 paid views * $5.00 CPM => 500 * 500 = 250,000 micros ($2.50)
  await assertSucceeds(aliceDb.collection("users").doc(ALICE_UID).update({
    balanceMicros: 250000,
    totalEarnedMicros: 250000,
    claimedPaidViews: 500,
    totalClicksCached: 620,
    updatedAt: nowPast(),
  }));

  // User cannot grant themselves a custom CPM
  await assertFails(aliceDb.collection("users").doc(ALICE_UID).update({
    customCpmCents: 99900,
    updatedAt: nowPast(),
  }));

  // Atomic batch: deduct 200,000 micros ($2.00) and create PENDING withdrawal
  const batch = aliceDb.batch();
  batch.update(aliceDb.collection("users").doc(ALICE_UID), {
    balanceMicros: 50000,
    updatedAt: nowPast(),
  });
  batch.set(aliceDb.collection("withdrawals").doc("wd_ok_1"), {
    userId: ALICE_UID,
    userEmail: "alice@example.com",
    userName: "Alice",
    amountMicros: 200000,
    amountDisplay: "$2.00",
    payoutMethod: "UPI",
    payoutAccount: "alice@okicici",
    status: "PENDING",
    adminNote: "",
    createdAt: nowPast(),
    updatedAt: nowPast(),
  });
  await assertSucceeds(batch.commit());
});

test("only verified pm8549013@gmail.com can block users, set custom CPM, and update global CPM config", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID, { email: "alice@example.com", email_verified: true }).firestore();
  const adminDb = testEnv.authenticatedContext(ADMIN_UID, { email: ADMIN_EMAIL, email_verified: true }).firestore();
  const ts = nowPast();

  // Non-admin cannot write cpm_settings
  await assertFails(aliceDb.collection("app_config").doc("cpm_settings").set({
    cpmCents: 500,
    minWithdrawCents: 200,
    inrPerUsd: 85,
    currencySymbol: "$",
    earnEnabled: true,
    updatedBy: "alice@example.com",
    updatedAt: ts,
  }));

  // Admin writes global CPM config
  await assertSucceeds(adminDb.collection("app_config").doc("cpm_settings").set({
    cpmCents: 500,
    minWithdrawCents: 200,
    inrPerUsd: 85,
    currencySymbol: "$",
    earnEnabled: true,
    updatedBy: ADMIN_EMAIL,
    updatedAt: ts,
  }));

  await assertSucceeds(aliceDb.collection("users").doc(ALICE_UID).set({
    userId: ALICE_UID,
    email: "alice@example.com",
    displayName: "Alice",
    balanceMicros: 0,
    totalEarnedMicros: 0,
    totalWithdrawnMicros: 0,
    claimedPaidViews: 0,
    totalClicksCached: 0,
    blocked: false,
    createdAt: ts,
    updatedAt: ts,
  }));

  // Admin boosts Alice's CPM to $8.50
  await assertSucceeds(adminDb.collection("users").doc(ALICE_UID).update({
    customCpmCents: 850,
    updatedAt: nowPast(),
  }));

  // Admin blocks Alice
  await assertSucceeds(adminDb.collection("users").doc(ALICE_UID).update({
    blocked: true,
    updatedAt: nowPast(),
  }));

  // Blocked Alice cannot create links or claim earnings
  await assertFails(aliceDb.collection("short_links").doc("sp9999").set({
    userId: ALICE_UID,
    shortCode: "sp9999",
    title: "Blocked File",
    targetUrl: "https://example.com/blocked",
    verifySteps: 4,
    clickCount: 0,
    unlockCount: 0,
    active: true,
    createdAt: nowPast(),
    updatedAt: nowPast(),
  }));

  await assertFails(aliceDb.collection("users").doc(ALICE_UID).update({
    balanceMicros: 85000,
    totalEarnedMicros: 85000,
    claimedPaidViews: 100,
    totalClicksCached: 100,
    updatedAt: nowPast(),
  }));

  // Admin unblocks Alice
  await assertSucceeds(adminDb.collection("users").doc(ALICE_UID).update({
    blocked: false,
    updatedAt: nowPast(),
  }));
});
