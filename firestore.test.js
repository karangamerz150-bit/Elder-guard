const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ELDER_UID = "elder_alice_101";
const OTHER_UID = "stranger_bob_202";
const CAREGIVER_UID = "caregiver_claire_303";
const CAREGIVER_EMAIL = "claire.family@example.com";
const UNVERIFIED_EMAIL = "claire.family@example.com";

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

function validContactPayload(userId, now = new Date(Date.now() - 2000)) {
  return {
    userId,
    name: "Priya Sharma",
    phoneNumber: "+919876543210",
    relationship: "Daughter",
    primaryContact: true,
    selectedForAlerts: true,
    createdAt: now,
    updatedAt: now,
  };
}

function validIncidentPayload(userId, now = new Date(Date.now() - 2000)) {
  return {
    userId,
    triggerSource: "AUTO_FALL",
    fallDirection: "FORWARD",
    status: "COUNTDOWN_ACTIVE",
    countdownDurationSec: 120,
    countdownStartEpochMs: Date.now() - 5000,
    userResponded: false,
    sosActivated: false,
    smsDispatched: false,
    recipientSummary: "Priya Sharma (+919876543210)",
    smsStatusSummary: "Countdown active (120s)",
    batteryPercent: 82,
    charging: false,
    createdAt: now,
    updatedAt: now,
  };
}

function validCareCirclePayload(
  elderUserId,
  authorizedCaregiverEmails = [CAREGIVER_EMAIL],
  locationSharingEnabled = true,
  now = new Date(Date.now() - 2000)
) {
  const base = {
    elderUserId,
    elderName: "Margaret Miller",
    monitoringActive: true,
    fallDetectionEnabled: true,
    locationSharingEnabled,
    batteryPercent: 78,
    charging: true,
    activeAlertStatus: "NONE",
    authorizedCaregiverEmails,
    createdAt: now,
    updatedAt: now,
  };
  if (locationSharingEnabled) {
    base.latitude = 28.6139;
    base.longitude = 77.2090;
    base.locationAccuracyMeters = 12.5;
    base.locationTimestampMs = Date.now() - 10000;
    base.mapsUrl = "https://maps.google.com/?q=28.6139,77.2090";
  }
  return base;
}

test("Unauthenticated user cannot read or write contacts, incidents, or care_circles", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  await assertFails(
    unauthDb.collection("users").doc(ELDER_UID).collection("contacts").get()
  );
  await assertFails(
    unauthDb
      .collection("users")
      .doc(ELDER_UID)
      .collection("contacts")
      .doc("c1")
      .set(validContactPayload(ELDER_UID))
  );
  await assertFails(
    unauthDb.collection("users").doc(ELDER_UID).collection("incidents").get()
  );
  await assertFails(unauthDb.collection("care_circles").doc(ELDER_UID).get());
  await assertFails(unauthDb.collection("care_circles").get());
});

test("Elder owner can create, read, list, update, and delete own contacts; cross-user and non-Indian numbers denied", async () => {
  const elderDb = testEnv.authenticatedContext(ELDER_UID).firestore();
  const otherDb = testEnv.authenticatedContext(OTHER_UID).firestore();
  const ref = elderDb
    .collection("users")
    .doc(ELDER_UID)
    .collection("contacts")
    .doc("contact_1");

  await assertSucceeds(ref.set(validContactPayload(ELDER_UID)));
  await assertSucceeds(ref.get());
  await assertSucceeds(
    elderDb.collection("users").doc(ELDER_UID).collection("contacts").get()
  );

  // Non-Indian number MUST be rejected by rules
  await assertFails(
    elderDb
      .collection("users")
      .doc(ELDER_UID)
      .collection("contacts")
      .doc("contact_us")
      .set({ ...validContactPayload(ELDER_UID), phoneNumber: "+15551234567" })
  );

  // Partial update succeeds
  await assertSucceeds(
    ref.update({
      name: "Priya S.",
      selectedForAlerts: false,
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Shadow field or @DocumentId "id" rejected on create
  await assertFails(
    elderDb
      .collection("users")
      .doc(ELDER_UID)
      .collection("contacts")
      .doc("contact_2")
      .set({ ...validContactPayload(ELDER_UID), id: "contact_2" })
  );

  // Future timestamp rejected
  await assertFails(
    elderDb
      .collection("users")
      .doc(ELDER_UID)
      .collection("contacts")
      .doc("contact_future")
      .set(validContactPayload(ELDER_UID, new Date(Date.now() + 60000)))
  );

  // Cross-user PII read/write rejected
  const otherRef = otherDb
    .collection("users")
    .doc(ELDER_UID)
    .collection("contacts")
    .doc("contact_1");
  await assertFails(otherRef.get());
  await assertFails(
    otherDb.collection("users").doc(ELDER_UID).collection("contacts").get()
  );
  await assertFails(otherRef.update({ name: "Hijacked" }));
  await assertFails(otherRef.delete());

  await assertSucceeds(ref.delete());
});

test("Incidents enforce owner isolation, partial updates, and terminal state locking", async () => {
  const elderDb = testEnv.authenticatedContext(ELDER_UID).firestore();
  const otherDb = testEnv.authenticatedContext(OTHER_UID).firestore();
  const ref = elderDb
    .collection("users")
    .doc(ELDER_UID)
    .collection("incidents")
    .doc("inc_1");

  await assertSucceeds(ref.set(validIncidentPayload(ELDER_UID)));

  // Transition COUNTDOWN_ACTIVE -> ALERT_SENT_TO_CARRIER -> ALERT_DELIVERED succeeds
  await assertSucceeds(
    ref.update({
      status: "ALERT_SENT_TO_CARRIER",
      sosActivated: true,
      smsDispatched: true,
      countdownEndEpochMs: Date.now(),
      smsStatusSummary: "Sent to carrier for Claire Johnson",
      updatedAt: new Date(Date.now() - 1000),
    })
  );
  await assertSucceeds(
    ref.update({
      status: "ALERT_DELIVERED",
      smsStatusSummary: "Delivered to Claire Johnson",
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Terminal state lock: once ALERT_DELIVERED, further mutations fail
  await assertFails(
    ref.update({
      status: "CANCELLED_BY_USER",
      userResponded: true,
      updatedAt: new Date(Date.now() - 200),
    })
  );

  // Cross-user access denied
  await assertFails(
    otherDb
      .collection("users")
      .doc(ELDER_UID)
      .collection("incidents")
      .doc("inc_1")
      .get()
  );
});

test("CareCircleStatus enforces verified caregiver email allowlist, private location flag, and read-only caregivers", async () => {
  const elderDb = testEnv.authenticatedContext(ELDER_UID).firestore();
  const caregiverDb = testEnv
    .authenticatedContext(CAREGIVER_UID, {
      email: CAREGIVER_EMAIL,
      email_verified: true,
    })
    .firestore();
  const unverifiedSpoofDb = testEnv
    .authenticatedContext("spoof_uid", {
      email: UNVERIFIED_EMAIL,
      email_verified: false,
    })
    .firestore();
  const strangerDb = testEnv
    .authenticatedContext(OTHER_UID, {
      email: "stranger@example.com",
      email_verified: true,
    })
    .firestore();

  const initialCreatedAt = new Date(Date.now() - 10000);
  const elderDoc = elderDb.collection("care_circles").doc(ELDER_UID);
  await assertSucceeds(
    elderDoc.set(
      validCareCirclePayload(ELDER_UID, [CAREGIVER_EMAIL], true, initialCreatedAt)
    )
  );

  // Verified authorized caregiver can GET and filtered-LIST
  await assertSucceeds(
    caregiverDb.collection("care_circles").doc(ELDER_UID).get()
  );
  await assertSucceeds(
    caregiverDb
      .collection("care_circles")
      .where("authorizedCaregiverEmails", "array-contains", CAREGIVER_EMAIL)
      .get()
  );

  // Caregiver cannot run unfiltered list or write/mutate elder status
  await assertFails(caregiverDb.collection("care_circles").get());
  await assertFails(
    caregiverDb
      .collection("care_circles")
      .doc(ELDER_UID)
      .update({ monitoringActive: false, updatedAt: new Date(Date.now() - 500) })
  );

  // Unverified email spoof rejected
  await assertFails(
    unverifiedSpoofDb.collection("care_circles").doc(ELDER_UID).get()
  );
  await assertFails(
    unverifiedSpoofDb
      .collection("care_circles")
      .where("authorizedCaregiverEmails", "array-contains", CAREGIVER_EMAIL)
      .get()
  );

  // Stranger rejected
  await assertFails(strangerDb.collection("care_circles").doc(ELDER_UID).get());

  // Privacy invariant: cannot store coordinates when locationSharingEnabled == false
  await assertFails(
    elderDb
      .collection("care_circles")
      .doc(ELDER_UID)
      .update({
        locationSharingEnabled: false,
        updatedAt: new Date(Date.now() - 500),
      })
  );

  // Revoking caregiver and stripping coordinates while preserving immutable createdAt succeeds
  const revokedPayload = validCareCirclePayload(
    ELDER_UID,
    [],
    false,
    initialCreatedAt
  );
  revokedPayload.updatedAt = new Date(Date.now() - 500);
  await assertSucceeds(elderDoc.set(revokedPayload));
  await assertFails(
    caregiverDb.collection("care_circles").doc(ELDER_UID).get()
  );
});

test("Medicine schedules enforce owner CRUD and opt-in verified family caregiver management", async () => {
  const elderDb = testEnv.authenticatedContext(ELDER_UID).firestore();
  const caregiverDb = testEnv
    .authenticatedContext(CAREGIVER_UID, {
      email: CAREGIVER_EMAIL,
      email_verified: true,
    })
    .firestore();
  const strangerDb = testEnv
    .authenticatedContext(OTHER_UID, {
      email: "stranger@example.com",
      email_verified: true,
    })
    .firestore();

  const now = new Date(Date.now() - 2000);
  const medPayload = {
    userId: ELDER_UID,
    name: "Blood Pressure Tablet",
    timesPerDay: 2,
    scheduledTimesCsv: "08:00,20:00",
    startDateKey: "2026-11-27",
    instructions: "After food",
    paused: false,
    createdAt: now,
    updatedAt: now,
  };

  // Care circle exists with allowFamilyMedicineManagement = false initially
  await assertSucceeds(
    elderDb.collection("care_circles").doc(ELDER_UID).set({
      ...validCareCirclePayload(ELDER_UID, [CAREGIVER_EMAIL], false, now),
      allowFamilyMedicineManagement: false,
    })
  );

  // Elder owner can create, read, update
  const elderMedRef = elderDb
    .collection("users")
    .doc(ELDER_UID)
    .collection("medicines")
    .doc("med_1");
  await assertSucceeds(elderMedRef.set(medPayload));
  await assertSucceeds(elderMedRef.get());

  // Caregiver DENIED when elder has not enabled allowFamilyMedicineManagement
  await assertFails(
    caregiverDb
      .collection("users")
      .doc(ELDER_UID)
      .collection("medicines")
      .doc("med_1")
      .get()
  );
  await assertFails(
    caregiverDb
      .collection("users")
      .doc(ELDER_UID)
      .collection("medicines")
      .doc("med_2")
      .set({ ...medPayload, name: "Vitamin D" })
  );

  // Elder opts IN to family medicine management
  await assertSucceeds(
    elderDb.collection("care_circles").doc(ELDER_UID).update({
      allowFamilyMedicineManagement: true,
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Verified authorized caregiver can now list, read, create, and update medicines, but NOT delete
  await assertSucceeds(
    caregiverDb
      .collection("users")
      .doc(ELDER_UID)
      .collection("medicines")
      .get()
  );
  await assertSucceeds(
    caregiverDb
      .collection("users")
      .doc(ELDER_UID)
      .collection("medicines")
      .doc("med_2")
      .set({ ...medPayload, name: "Morning Tablet" })
  );
  await assertFails(
    caregiverDb
      .collection("users")
      .doc(ELDER_UID)
      .collection("medicines")
      .doc("med_2")
      .delete()
  );

  // Stranger is ALWAYS denied
  await assertFails(
    strangerDb
      .collection("users")
      .doc(ELDER_UID)
      .collection("medicines")
      .get()
  );

  // Owner can delete
  await assertSucceeds(elderMedRef.delete());
});
