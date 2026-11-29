const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "rider_alice_101";
const BOB_UID = "rider_bob_202";

const [emulatorHost, emulatorPortStr] = (
  process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085"
).split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

function pastTimestamp(msAgo = 2000) {
  return new Date(Date.now() - msAgo);
}

function futureTimestamp() {
  return new Date(Date.now() + 120000);
}

function validProfilePayload(uid, createdAt = pastTimestamp(5000)) {
  return {
    userId: uid,
    displayName: "Ravi Kumar",
    cityName: "Bengaluru",
    languageCode: "kn",
    assistantName: "Rider Bol",
    vehicleMode: "BIKE",
    fuelType: "PETROL",
    mileageKmPerUnit: 48.0,
    currentFuelPercent: 65,
    selectedPackagesCsv: "com.application.zomato.delivery,in.swiggy.deliveryapp",
    createdAt,
    updatedAt: createdAt,
  };
}

function validOrderPayload(uid, status = "INCOMING", createdAt = pastTimestamp(5000)) {
  return {
    userId: uid,
    platformName: "Zomato",
    packageName: "com.application.zomato.delivery",
    restaurantName: "Meghana Foods Koramangala",
    pickupArea: "Koramangala 5th Block",
    dropArea: "HSR Layout Sector 2",
    distanceKm: 4.2,
    estimatedMinutes: 18,
    trafficLevel: "Moderate",
    grossPayInr: 78.0,
    fuelCostInr: 9.0,
    netPayInr: 69.0,
    competingRidersCount: 3,
    status,
    createdAt,
    updatedAt: createdAt,
  };
}

function validShiftReportPayload(uid, createdAt = pastTimestamp(3000)) {
  return {
    userId: uid,
    deliveriesDone: 14,
    declinedCount: 2,
    totalDistanceKm: 58.5,
    totalGrossInr: 1120.0,
    totalFuelCostInr: 126.0,
    totalNetProfitInr: 994.0,
    totalLossInr: 0.0,
    remainingFuelPercent: 42,
    remainingRangeKm: 221,
    appBreakdownSummary: "Zomato: 8 orders (Rs 560 net) | Swiggy: 6 orders (Rs 434 net)",
    createdAt,
    updatedAt: createdAt,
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

test("Unauthenticated users cannot read or write any collection", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).get());
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).set(validProfilePayload(ALICE_UID))
  );
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).collection("orders").get()
  );
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).collection("shiftReports").get()
  );
});

test("Owner can create and partially update RiderCloudProfile; shadow fields & immutable edits fail", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const createdAt = pastTimestamp(10000);

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).set(validProfilePayload(ALICE_UID, createdAt))
  );

  // Partial update of mutable profile fields succeeds
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).update({
      cityName: "Mysuru",
      currentFuelPercent: 54,
      updatedAt: pastTimestamp(1000),
    })
  );

  // Rejects immutable createdAt mutation
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      createdAt: pastTimestamp(500),
      updatedAt: pastTimestamp(500),
    })
  );

  // Rejects ghost field injection ("isAdmin")
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      isAdmin: true,
      updatedAt: pastTimestamp(500),
    })
  );

  // Rejects future timestamp tampering
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      cityName: "Pune",
      updatedAt: futureTimestamp(),
    })
  );
});

test("Orders: Kotlin create/update/list succeed, @DocumentId 'id' fails, terminal DELIVERED locks updates", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const createdAt = pastTimestamp(10000);
  const ordersCol = aliceDb.collection("users").doc(ALICE_UID).collection("orders");

  // Empty subcollection list succeeds
  await assertSucceeds(ordersCol.get());

  // Valid create succeeds
  await assertSucceeds(ordersCol.doc("order_1").set(validOrderPayload(ALICE_UID, "INCOMING", createdAt)));

  // Rejects extra @DocumentId 'id' field on create
  await assertFails(
    ordersCol.doc("order_bad_id").set({
      id: "order_bad_id",
      ...validOrderPayload(ALICE_UID, "INCOMING", createdAt),
    })
  );

  // Transition INCOMING -> ACCEPTED -> DELIVERED succeeds
  await assertSucceeds(
    ordersCol.doc("order_1").update({
      status: "ACCEPTED",
      updatedAt: pastTimestamp(2000),
    })
  );
  await assertSucceeds(
    ordersCol.doc("order_1").update({
      status: "DELIVERED",
      updatedAt: pastTimestamp(1000),
    })
  );

  // Terminal state lock: updating a DELIVERED order must fail
  await assertFails(
    ordersCol.doc("order_1").update({
      status: "INCOMING",
      updatedAt: pastTimestamp(500),
    })
  );
});

test("ShiftReports and ChatTurns enforce owner isolation and schema validation", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();

  const aliceReports = aliceDb.collection("users").doc(ALICE_UID).collection("shiftReports");
  await assertSucceeds(
    aliceReports.doc("shift_2026_11_29").set(validShiftReportPayload(ALICE_UID))
  );
  await assertSucceeds(aliceReports.get());

  const aliceChat = aliceDb.collection("users").doc(ALICE_UID).collection("chatTurns");
  await assertSucceeds(
    aliceChat.doc("turn_1").set({
      userId: ALICE_UID,
      role: "user",
      text: "Tell me about the deliveries near me",
      createdAt: pastTimestamp(1000),
    })
  );

  // Cross-user isolation: Bob cannot read or write Alice's data
  await assertFails(bobDb.collection("users").doc(ALICE_UID).get());
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("orders").get());
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("shiftReports").get());
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("chatTurns").get());
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("orders").doc("hijack_1").set(
      validOrderPayload(BOB_UID)
    )
  );
});
