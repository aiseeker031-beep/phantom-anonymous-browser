const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_owner_123";
const ALICE_EMAIL = "alice@phantom.dev";
const BOB_UID = "bob_member_456";
const BOB_EMAIL = "bob@phantom.dev";
const MALLORY_UID = "mallory_attacker_789";
const MALLORY_EMAIL = "mallory@evil.test";

const [emulatorHost, emulatorPortStr] = (
  process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085"
).split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

function validProfilePayload(ownerId, overrides = {}) {
  const now = new Date(Date.now() - 2000);
  return {
    ownerId,
    name: "Stealth Alpha",
    groupName: "Research",
    tags: ["eu", "clean"],
    osTarget: "WINDOWS",
    fingerprint: {
      userAgent: "Mozilla/5.0 (Windows NT 10.0; Win64; x64) Chrome/131.0.0.0",
      canvasNoiseEnabled: true,
      webglVendor: "NVIDIA Corporation",
      webglRenderer: "NVIDIA GeForce RTX 4070",
      audioMaskEnabled: true,
      hardwareConcurrency: 8,
      deviceMemoryGb: 16,
      screenWidth: 1920,
      screenHeight: 1080,
      colorDepth: 24,
      pixelRatio: 1.0,
      fontControlEnabled: true,
      mediaDevicesMode: "SPOOFED",
      clientHintsSync: true,
      blockBatterySensors: true,
    },
    network: {
      proxyProtocol: "SOCKS5",
      proxyHost: "nl-ams.proxy.net",
      proxyPort: 1080,
      webrtcMode: "PROXY_IP",
      dnsLeakProtection: true,
      autoGeoSync: true,
      timezone: "Europe/Amsterdam",
      language: "en-NL,en;q=0.9",
      latitude: 52.3676,
      longitude: 4.9041,
    },
    adBlockEnabled: true,
    extensions: [
      { id: "ext_dark", name: "Stealth Dark CSS", enabled: true, script: "/* css */" },
    ],
    bookmarks: [
      { title: "DuckDuckGo", url: "https://duckduckgo.com" },
    ],
    openTabs: [
      { tabId: "tab_1", title: "New Tab", url: "about:blank" },
    ],
    encryptedSecrets: "v1:gcm:base64ciphertext==",
    createdAt: now,
    updatedAt: now,
    ...overrides,
  };
}

function validSharePayload(overrides = {}) {
  const now = new Date(Date.now() - 2000);
  return {
    ownerId: ALICE_UID,
    ownerEmail: ALICE_EMAIL,
    profileId: "prof_1",
    profileName: "Stealth Alpha",
    memberEmail: BOB_EMAIL,
    role: "EDIT",
    osTarget: "WINDOWS",
    fingerprintSummary: "Win11 · RTX 4070 · 8c/16GB · 1920x1080",
    proxyHostMasked: "Amsterdam, NL (SOCKS5 · credentials redacted)",
    notes: "Use for EU QA only",
    credentialsRedacted: true,
    createdAt: now,
    updatedAt: now,
    ...overrides,
  };
}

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

test("Unauthenticated users cannot read or write profiles, backups, or shares", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).collection("profiles").get()
  );
  await assertFails(
    unauthDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("profiles")
      .doc("prof_1")
      .set(validProfilePayload(ALICE_UID))
  );
  await assertFails(unauthDb.collection("shared_profiles").get());
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).collection("vault_backups").get()
  );
});

test("Owner can CRUD own isolated profiles and partial updates preserve createdAt", async () => {
  const aliceDb = testEnv
    .authenticatedContext(ALICE_UID, { email: ALICE_EMAIL, email_verified: true })
    .firestore();
  const col = aliceDb.collection("users").doc(ALICE_UID).collection("profiles");

  await assertSucceeds(col.doc("prof_1").set(validProfilePayload(ALICE_UID)));
  await assertSucceeds(col.get());
  await assertSucceeds(col.doc("prof_1").get());

  // Partial update of mutable fields succeeds
  await assertSucceeds(
    col.doc("prof_1").update({
      name: "Stealth Beta",
      adBlockEnabled: false,
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Reject ghost field shadow update
  await assertFails(
    col.doc("prof_1").update({
      isAdmin: true,
      updatedAt: new Date(Date.now() - 400),
    })
  );

  // Reject immutable createdAt mutation
  await assertFails(
    col.doc("prof_1").update({
      createdAt: new Date(Date.now() - 300),
      updatedAt: new Date(Date.now() - 300),
    })
  );

  // Reject @DocumentId 'id' inside create body
  await assertFails(
    col.doc("prof_2").set(validProfilePayload(ALICE_UID, { id: "prof_2" }))
  );

  // Reject future timestamp tampering
  await assertFails(
    col
      .doc("prof_3")
      .set(validProfilePayload(ALICE_UID, { createdAt: new Date(Date.now() + 60000) }))
  );

  await assertSucceeds(col.doc("prof_1").delete());
});

test("Cross-user access to profiles and encrypted backups is strictly denied", async () => {
  const aliceDb = testEnv
    .authenticatedContext(ALICE_UID, { email: ALICE_EMAIL, email_verified: true })
    .firestore();
  await assertSucceeds(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("profiles")
      .doc("prof_1")
      .set(validProfilePayload(ALICE_UID))
  );
  const now = new Date(Date.now() - 1000);
  await assertSucceeds(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("vault_backups")
      .doc("bk_1")
      .set({
        ownerId: ALICE_UID,
        label: "Nightly Vault",
        profileCount: 1,
        encryptedBlob: "AES256GCM:blobdata",
        checksumSha256: "0123456789abcdef0123456789abcdef",
        createdAt: now,
        updatedAt: now,
      })
  );

  const bobDb = testEnv
    .authenticatedContext(BOB_UID, { email: BOB_EMAIL, email_verified: true })
    .firestore();
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("profiles").get()
  );
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("profiles").doc("prof_1").get()
  );
  await assertFails(
    bobDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("vault_backups")
      .doc("bk_1")
      .get()
  );
});

test("Team collaboration enforces role permissions, verified email, and redacted credentials", async () => {
  const aliceDb = testEnv
    .authenticatedContext(ALICE_UID, { email: ALICE_EMAIL, email_verified: true })
    .firestore();
  const bobDb = testEnv
    .authenticatedContext(BOB_UID, { email: BOB_EMAIL, email_verified: true })
    .firestore();
  const bobUnverifiedDb = testEnv
    .authenticatedContext(BOB_UID, { email: BOB_EMAIL, email_verified: false })
    .firestore();
  const malloryDb = testEnv
    .authenticatedContext(MALLORY_UID, { email: MALLORY_EMAIL, email_verified: true })
    .firestore();

  // Reject unredacted credentials share
  await assertFails(
    aliceDb
      .collection("shared_profiles")
      .doc("share_bad")
      .set(validSharePayload({ credentialsRedacted: false }))
  );

  // Owner creates valid redacted share for Bob (EDIT role)
  await assertSucceeds(
    aliceDb.collection("shared_profiles").doc("share_1").set(validSharePayload())
  );

  // Scoped owner list query succeeds; unfiltered query fails
  await assertSucceeds(
    aliceDb.collection("shared_profiles").where("ownerId", "==", ALICE_UID).get()
  );
  await assertFails(aliceDb.collection("shared_profiles").get());

  // Verified Bob can list shares addressed to his email
  await assertSucceeds(
    bobDb.collection("shared_profiles").where("memberEmail", "==", BOB_EMAIL).get()
  );

  // Unverified email spoof attempt fails
  await assertFails(
    bobUnverifiedDb
      .collection("shared_profiles")
      .where("memberEmail", "==", BOB_EMAIL)
      .get()
  );

  // Mallory cannot read or list Alice/Bob's share
  await assertFails(malloryDb.collection("shared_profiles").doc("share_1").get());

  // Bob (EDIT role) can update notes
  await assertSucceeds(
    bobDb.collection("shared_profiles").doc("share_1").update({
      notes: "Updated QA notes",
      updatedAt: new Date(Date.now() - 400),
    })
  );

  // Bob CANNOT escalate role or change ownerId
  await assertFails(
    bobDb.collection("shared_profiles").doc("share_1").update({
      role: "VIEW",
      updatedAt: new Date(Date.now() - 300),
    })
  );

  // Owner downgrades Bob to VIEW -> Bob can no longer update notes
  await assertSucceeds(
    aliceDb.collection("shared_profiles").doc("share_1").update({
      role: "VIEW",
      updatedAt: new Date(Date.now() - 200),
    })
  );
  await assertFails(
    bobDb.collection("shared_profiles").doc("share_1").update({
      notes: "Should be blocked",
      updatedAt: new Date(Date.now() - 100),
    })
  );

  // Owner revokes share
  await assertSucceeds(aliceDb.collection("shared_profiles").doc("share_1").delete());
});
