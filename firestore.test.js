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

test("publisher wallet allows CPM earnings sync and atomic withdrawal batch, rejects forged balance", async () => {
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
    createdAt: ts,
    updatedAt: ts,
  }));

  // 200 paid views * ₹320.00 CPM => 200 * 32000 = 6,400,000 micros (₹64.00)
  await assertSucceeds(aliceDb.collection("users").doc(ALICE_UID).update({
    balanceMicros: 6400000,
    totalEarnedMicros: 6400000,
    claimedPaidViews: 200,
    totalClicksCached: 250,
    updatedAt: nowPast(),
  }));

  await assertFails(aliceDb.collection("users").doc(ALICE_UID).update({
    balanceMicros: 99999999,
    totalEarnedMicros: 99999999,
    claimedPaidViews: 200,
    totalClicksCached: 250,
    updatedAt: nowPast(),
  }));

  // Withdrawal without deducting wallet balance fails
  await assertFails(aliceDb.collection("withdrawals").doc("wd_bad_1").set({
    userId: ALICE_UID,
    userEmail: "alice@example.com",
    userName: "Alice",
    amountMicros: 5000000,
    amountDisplay: "₹50.00",
    payoutMethod: "UPI",
    payoutAccount: "alice@okicici",
    status: "PENDING",
    adminNote: "",
    createdAt: nowPast(),
    updatedAt: nowPast(),
  }));

  const batch = aliceDb.batch();
  batch.update(aliceDb.collection("users").doc(ALICE_UID), {
    balanceMicros: 1400000,
    updatedAt: nowPast(),
  });
  batch.set(aliceDb.collection("withdrawals").doc("wd_ok_1"), {
    userId: ALICE_UID,
    userEmail: "alice@example.com",
    userName: "Alice",
    amountMicros: 5000000,
    amountDisplay: "₹50.00",
    payoutMethod: "UPI",
    payoutAccount: "alice@okicici",
    status: "PENDING",
    adminNote: "",
    createdAt: nowPast(),
    updatedAt: nowPast(),
  });
  await assertSucceeds(batch.commit());
});

test("non-admin users cannot access admin actions or update cpm_settings", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID, { email: "alice@example.com", email_verified: true }).firestore();

  await assertFails(aliceDb.collection("app_config").doc("cpm_settings").set({
    cpmCents: 32000,
    minWithdrawCents: 5000,
    currencySymbol: "₹",
    earnEnabled: true,
    updatedBy: "alice@example.com",
    updatedAt: nowPast(),
  }));

  const unverifiedAdminDb = testEnv.authenticatedContext(ADMIN_UID, { email: ADMIN_EMAIL, email_verified: false }).firestore();
  await assertFails(unverifiedAdminDb.collection("app_config").doc("cpm_settings").set({
    cpmCents: 32000,
    minWithdrawCents: 5000,
    currencySymbol: "₹",
    earnEnabled: true,
    updatedBy: ADMIN_EMAIL,
    updatedAt: nowPast(),
  }));
});

test("only verified pm8549013@gmail.com can manage cpm_settings and process withdrawals", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID, { email: "alice@example.com", email_verified: true }).firestore();
  const adminDb = testEnv.authenticatedContext(ADMIN_UID, { email: ADMIN_EMAIL, email_verified: true }).firestore();
  const ts = nowPast();

  await assertSucceeds(adminDb.collection("app_config").doc("cpm_settings").set({
    cpmCents: 35000,
    minWithdrawCents: 5000,
    currencySymbol: "₹",
    earnEnabled: true,
    updatedBy: ADMIN_EMAIL,
    updatedAt: ts,
  }));

  await assertSucceeds(aliceDb.collection("app_config").doc("cpm_settings").get());

  await assertSucceeds(aliceDb.collection("users").doc(ALICE_UID).set({
    userId: ALICE_UID,
    email: "alice@example.com",
    displayName: "Alice",
    balanceMicros: 0,
    totalEarnedMicros: 0,
    totalWithdrawnMicros: 0,
    claimedPaidViews: 0,
    totalClicksCached: 0,
    createdAt: ts,
    updatedAt: ts,
  }));

  await assertSucceeds(aliceDb.collection("users").doc(ALICE_UID).update({
    balanceMicros: 6000000,
    totalEarnedMicros: 6000000,
    claimedPaidViews: 200,
    totalClicksCached: 240,
    updatedAt: nowPast(),
  }));

  const withdrawBatch = aliceDb.batch();
  withdrawBatch.update(aliceDb.collection("users").doc(ALICE_UID), {
    balanceMicros: 1000000,
    updatedAt: nowPast(),
  });
  withdrawBatch.set(aliceDb.collection("withdrawals").doc("wd_pay_1"), {
    userId: ALICE_UID,
    userEmail: "alice@example.com",
    userName: "Alice",
    amountMicros: 5000000,
    amountDisplay: "₹50.00",
    payoutMethod: "UPI",
    payoutAccount: "alice@okicici",
    status: "PENDING",
    adminNote: "",
    createdAt: nowPast(),
    updatedAt: nowPast(),
  });
  await assertSucceeds(withdrawBatch.commit());

  const payBatch = adminDb.batch();
  payBatch.update(adminDb.collection("withdrawals").doc("wd_pay_1"), {
    status: "PAID",
    adminNote: "Sent via UPI",
    updatedAt: nowPast(),
  });
  payBatch.update(adminDb.collection("users").doc(ALICE_UID), {
    totalWithdrawnMicros: 5000000,
    updatedAt: nowPast(),
  });
  await assertSucceeds(payBatch.commit());

  await assertFails(adminDb.collection("withdrawals").doc("wd_pay_1").update({
    status: "REJECTED",
    adminNote: "Double change",
    updatedAt: nowPast(),
  }));
});
