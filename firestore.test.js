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

test("Unauthenticated users cannot read or write profiles, leaderboard, or match rooms", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).get());
  await assertFails(unauthDb.collection("leaderboard").where("season", "==", "S1").get());
  await assertFails(unauthDb.collection("match_rooms").where("status", "==", "WAITING").get());
});

test("User profile: owner create, partial update, and cross-user denial", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const now = new Date(Date.now() - 2000);

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).set({
      userId: ALICE_UID,
      callsign: "ApexWolf",
      selectedSkin: "VANGUARD",
      unlockedSkins: ["VANGUARD"],
      preferredMode: "SQUAD",
      graphicsTier: "ULTRA",
      rankPoints: 1000,
      coins: 500,
      wins: 0,
      kills: 0,
      matchesPlayed: 0,
      createdAt: now,
      updatedAt: now,
    })
  );

  // Owner partial update succeeds
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).update({
      selectedSkin: "SPECTRE",
      unlockedSkins: ["VANGUARD", "SPECTRE"],
      coins: 200,
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Reject ghost field / shadow update
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      isAdmin: true,
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Reject Bob reading or updating Alice's private profile
  await assertFails(bobDb.collection("users").doc(ALICE_UID).get());
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).update({
      coins: 99999,
      updatedAt: new Date(Date.now() - 500),
    })
  );
});

test("Leaderboard: season-filtered query succeeds, unfiltered fails, cross-user write denied", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const now = new Date(Date.now() - 2000);

  await assertSucceeds(
    aliceDb.collection("leaderboard").doc(ALICE_UID).set({
      userId: ALICE_UID,
      callsign: "ApexWolf",
      selectedSkin: "VANGUARD",
      season: "S1",
      rankPoints: 1250,
      wins: 2,
      kills: 18,
      createdAt: now,
      updatedAt: now,
    })
  );

  await assertSucceeds(
    bobDb.collection("leaderboard").where("season", "==", "S1").get()
  );
  await assertFails(bobDb.collection("leaderboard").get());
  await assertFails(
    bobDb.collection("leaderboard").doc(ALICE_UID).update({
      rankPoints: 0,
      updatedAt: new Date(Date.now() - 1000),
    })
  );
});

test("Match room lifecycle: create, join, combatant sync, and terminal state lock", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const now = new Date(Date.now() - 5000);

  await assertSucceeds(
    aliceDb.collection("match_rooms").doc("room_br50_1").set({
      hostId: ALICE_UID,
      mode: "SQUAD",
      mapName: "KAIROS_ISLAND",
      status: "WAITING",
      joinCode: "BR50XY",
      maxPlayers: 50,
      humanCount: 1,
      memberUids: [ALICE_UID],
      zonePhase: 0,
      zoneRadius: 240.0,
      createdAt: now,
      updatedAt: now,
    })
  );

  // Filtered waiting query succeeds; unfiltered fails
  await assertSucceeds(
    bobDb.collection("match_rooms").where("status", "==", "WAITING").get()
  );
  await assertFails(bobDb.collection("match_rooms").get());

  // Bob joins waiting room
  await assertSucceeds(
    bobDb.collection("match_rooms").doc("room_br50_1").update({
      memberUids: [ALICE_UID, BOB_UID],
      humanCount: 2,
      updatedAt: new Date(Date.now() - 3000),
    })
  );

  // Bob creates his own combatant document inside the room
  await assertSucceeds(
    bobDb.collection("match_rooms").doc("room_br50_1").collection("combatants").doc(BOB_UID).set({
      playerId: BOB_UID,
      roomId: "room_br50_1",
      callsign: "CyberFox",
      skin: "SPECTRE",
      squadSlot: 2,
      posX: 12.5,
      posY: 180.0,
      posZ: -22.0,
      yawDeg: 45.0,
      health: 100,
      kills: 0,
      weaponId: "AR_APEX",
      alive: true,
      micActive: false,
      createdAt: now,
      updatedAt: now,
    })
  );

  // Alice cannot write Bob's combatant doc
  await assertFails(
    aliceDb.collection("match_rooms").doc("room_br50_1").collection("combatants").doc(BOB_UID).update({
      health: 0,
      updatedAt: new Date(Date.now() - 2000),
    })
  );

  // Bob can list combatants with matching roomId filter
  await assertSucceeds(
    bobDb.collection("match_rooms").doc("room_br50_1").collection("combatants").where("roomId", "==", "room_br50_1").get()
  );

  // Host transitions room to FINISHED and locks terminal state
  await assertSucceeds(
    aliceDb.collection("match_rooms").doc("room_br50_1").update({
      status: "FINISHED",
      winnerUid: ALICE_UID,
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  await assertFails(
    aliceDb.collection("match_rooms").doc("room_br50_1").update({
      status: "ACTIVE",
      updatedAt: new Date(Date.now() - 500),
    })
  );
});

test("Match history subcollection: owner only", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const now = new Date(Date.now() - 1000);

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("match_history").doc("m1").set({
      mode: "SOLO",
      placement: 1,
      kills: 7,
      damageDealt: 1120,
      survivalSeconds: 420,
      coinsEarned: 350,
      rpDelta: 65,
      skinUsed: "VALKYRIE",
      createdAt: now,
    })
  );

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("match_history").get()
  );
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("match_history").get()
  );
});
