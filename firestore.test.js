const {
  initializeTestEnvironment,
  assertSucceeds,
  assertFails,
} = require("@firebase/rules-unit-testing");
const { describe, it, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const HOMEOWNER_UID = "user_sajib";
const ROOMMATE_UID = "user_alif";
const OUTSIDER_UID = "user_stranger";
const HOUSEHOLD_ID = "hh_marfa_01";
const INVITE_CODE = "MARFA924";

let testEnv;

function pastDate(msAgo = 2000) {
  return new Date(Date.now() - msAgo);
}

function baseHouseholdDoc(overrides = {}) {
  const ts = pastDate();
  return {
    name: "MARFA",
    inviteCode: INVITE_CODE,
    currencySymbol: "$",
    memberUids: [HOMEOWNER_UID],
    members: {
      [HOMEOWNER_UID]: {
        name: "Sajib",
        avatarColorHex: "#059669",
        openingBalanceCents: 0,
        linkedUid: HOMEOWNER_UID,
      },
    },
    rentIncludesElectricity: true,
    fixedRentCents: 93500,
    allowRoommatesRentSplit: true,
    createdByUid: HOMEOWNER_UID,
    createdAt: ts,
    updatedAt: ts,
    ...overrides,
  };
}

function baseExpenseDoc(overrides = {}) {
  const ts = pastDate();
  return {
    title: "Walmart Groceries",
    merchant: "Walmart",
    category: "FOOD_GROCERIES",
    monthKey: "2026-04",
    totalCents: 4500,
    paidByMemberId: HOMEOWNER_UID,
    splitType: "EQUAL",
    splits: { [HOMEOWNER_UID]: 2250, [ROOMMATE_UID]: 2250 },
    hasReceipt: false,
    accessCode: INVITE_CODE,
    memberUids: [HOMEOWNER_UID],
    createdByUid: HOMEOWNER_UID,
    createdAt: ts,
    updatedAt: ts,
    ...overrides,
  };
}

describe("RoomLedger Zero-Trust Authenticated Firestore Security Rules", () => {
  before(async () => {
    testEnv = await initializeTestEnvironment({
      projectId: PROJECT_ID,
      firestore: {
        host: "127.0.0.1",
        port: 8085,
        rules: fs.readFileSync("firestore.rules", "utf8"),
      },
    });
  });

  after(async () => {
    await testEnv.cleanup();
  });

  beforeEach(async () => {
    await testEnv.clearFirestore();
  });

  async function seedHouseholdWithRoommate() {
    await testEnv.withSecurityRulesDisabled(async (ctx) => {
      const db = ctx.firestore();
      await db.collection("households").doc(HOUSEHOLD_ID).set(
        baseHouseholdDoc({
          memberUids: [HOMEOWNER_UID, ROOMMATE_UID],
          members: {
            [HOMEOWNER_UID]: {
              name: "Sajib",
              avatarColorHex: "#059669",
              openingBalanceCents: 0,
              linkedUid: HOMEOWNER_UID,
            },
            [ROOMMATE_UID]: {
              name: "Alif",
              avatarColorHex: "#0284C7",
              openingBalanceCents: 0,
              linkedUid: ROOMMATE_UID,
            },
          },
        })
      );
      await db.collection("inviteCodes").doc(INVITE_CODE).set({
        code: INVITE_CODE,
        householdId: HOUSEHOLD_ID,
        householdName: "MARFA",
        createdByUid: HOMEOWNER_UID,
        createdAt: pastDate(),
      });
      await db
        .collection("households")
        .doc(HOUSEHOLD_ID)
        .collection("expenses")
        .doc("exp_old_1")
        .set(baseExpenseDoc());
    });
  }

  it("blocks unauthenticated users from reading or writing EVERY collection", async () => {
    await seedHouseholdWithRoommate();
    const anonDb = testEnv.unauthenticatedContext().firestore();

    await assertFails(anonDb.collection("users").doc(HOMEOWNER_UID).get());
    await assertFails(anonDb.collection("inviteCodes").doc(INVITE_CODE).get());
    await assertFails(anonDb.collection("households").doc(HOUSEHOLD_ID).get());
    await assertFails(
      anonDb.collection("households").doc(HOUSEHOLD_ID).collection("expenses").get()
    );
    await assertFails(
      anonDb
        .collection("households")
        .doc(HOUSEHOLD_ID)
        .collection("expenses")
        .doc("exp_old_1")
        .get()
    );
    await assertFails(
      anonDb
        .collection("households")
        .doc(HOUSEHOLD_ID)
        .collection("expenses")
        .doc("exp_anon")
        .set(baseExpenseDoc())
    );
    await assertFails(
      anonDb.collection("households").doc(HOUSEHOLD_ID).update({
        "members.rm_hack": {
          name: "Hacker",
          avatarColorHex: "#000",
          openingBalanceCents: 0,
          linkedUid: "",
        },
        updatedAt: pastDate(),
      })
    );
  });

  it("enforces strict owner-only PII isolation on /users/{userId}", async () => {
    const ownerDb = testEnv.authenticatedContext(HOMEOWNER_UID).firestore();
    const strangerDb = testEnv.authenticatedContext(OUTSIDER_UID).firestore();
    const ts = pastDate();

    await assertSucceeds(
      ownerDb.collection("users").doc(HOMEOWNER_UID).set({
        userId: HOMEOWNER_UID,
        displayName: "Sajib",
        email: "sajib@gmail.com",
        notificationsEnabled: true,
        createdAt: ts,
        updatedAt: ts,
      })
    );

    await assertSucceeds(ownerDb.collection("users").doc(HOMEOWNER_UID).get());
    await assertFails(strangerDb.collection("users").doc(HOMEOWNER_UID).get());
    await assertFails(
      strangerDb.collection("users").doc(HOMEOWNER_UID).update({
        displayName: "Tampered",
        updatedAt: pastDate(500),
      })
    );
  });

  it("allows homeowner to create household + invite code and blocks inviteCode listing", async () => {
    const ownerDb = testEnv.authenticatedContext(HOMEOWNER_UID).firestore();
    const roommateDb = testEnv.authenticatedContext(ROOMMATE_UID).firestore();

    const batch = ownerDb.batch();
    batch.set(ownerDb.collection("households").doc(HOUSEHOLD_ID), baseHouseholdDoc());
    batch.set(ownerDb.collection("inviteCodes").doc(INVITE_CODE), {
      code: INVITE_CODE,
      householdId: HOUSEHOLD_ID,
      householdName: "MARFA",
      createdByUid: HOMEOWNER_UID,
      createdAt: pastDate(),
    });
    await assertSucceeds(batch.commit());

    // Signed-in roommate can get specific invite code, never list all invite codes
    await assertSucceeds(roommateDb.collection("inviteCodes").doc(INVITE_CODE).get());
    await assertFails(roommateDb.collection("inviteCodes").get());
  });

  it("allows signed-in roommate to join via invite code and immediately read historical expenses", async () => {
    await testEnv.withSecurityRulesDisabled(async (ctx) => {
      const db = ctx.firestore();
      await db.collection("households").doc(HOUSEHOLD_ID).set(baseHouseholdDoc());
      await db.collection("inviteCodes").doc(INVITE_CODE).set({
        code: INVITE_CODE,
        householdId: HOUSEHOLD_ID,
        householdName: "MARFA",
        createdByUid: HOMEOWNER_UID,
        createdAt: pastDate(),
      });
      await db
        .collection("households")
        .doc(HOUSEHOLD_ID)
        .collection("expenses")
        .doc("exp_history_1")
        .set(baseExpenseDoc());
    });

    const roommateDb = testEnv.authenticatedContext(ROOMMATE_UID).firestore();

    // Before joining, roommate cannot read household expenses
    await assertFails(
      roommateDb.collection("households").doc(HOUSEHOLD_ID).collection("expenses").get()
    );

    // Roommate can read household via invite code and join with verified UID
    await assertSucceeds(roommateDb.collection("households").doc(HOUSEHOLD_ID).get());
    await assertSucceeds(
      roommateDb.collection("households").doc(HOUSEHOLD_ID).update({
        memberUids: [HOMEOWNER_UID, ROOMMATE_UID],
        [`members.${ROOMMATE_UID}`]: {
          name: "Alif",
          avatarColorHex: "#0284C7",
          openingBalanceCents: 0,
          linkedUid: ROOMMATE_UID,
        },
        updatedAt: pastDate(500),
      })
    );

    // After joining, roommate immediately sees historical expenses and can log new expenses + receipts
    await assertSucceeds(
      roommateDb.collection("households").doc(HOUSEHOLD_ID).collection("expenses").get()
    );
    await assertSucceeds(
      roommateDb
        .collection("households")
        .doc(HOUSEHOLD_ID)
        .collection("expenses")
        .doc("exp_new_2")
        .set(
          baseExpenseDoc({
            title: "Target Paper Towels",
            merchant: "Target",
            totalCents: 1850,
            paidByMemberId: ROOMMATE_UID,
            hasReceipt: true,
            receiptDateLabel: "Apr 14, 2026",
            receiptTimeLabel: "6:15 PM",
            receiptLocationLabel: "Target · Austin, TX",
            memberUids: [HOMEOWNER_UID, ROOMMATE_UID],
            createdByUid: ROOMMATE_UID,
          })
        )
    );
    await assertSucceeds(
      roommateDb
        .collection("households")
        .doc(HOUSEHOLD_ID)
        .collection("receipts")
        .doc("exp_new_2")
        .set({
          expenseId: "exp_new_2",
          imageBase64: "dGVzdGltYWdl",
          mimeType: "image/jpeg",
          accessCode: INVITE_CODE,
          memberUids: [HOMEOWNER_UID, ROOMMATE_UID],
          uploadedByUid: ROOMMATE_UID,
          createdAt: pastDate(500),
        })
    );

    // Roommate cannot spoof createdByUid as homeowner
    await assertFails(
      roommateDb
        .collection("households")
        .doc(HOUSEHOLD_ID)
        .collection("expenses")
        .doc("exp_spoof")
        .set(
          baseExpenseDoc({
            memberUids: [HOMEOWNER_UID, ROOMMATE_UID],
            createdByUid: HOMEOWNER_UID,
          })
        )
    );
  });

  it("blocks outsiders from reading or writing household subcollections or modifying settings", async () => {
    await seedHouseholdWithRoommate();
    const outsiderDb = testEnv.authenticatedContext(OUTSIDER_UID).firestore();

    await assertFails(
      outsiderDb.collection("households").doc(HOUSEHOLD_ID).collection("expenses").get()
    );
    await assertFails(
      outsiderDb
        .collection("households")
        .doc(HOUSEHOLD_ID)
        .collection("expenses")
        .doc("exp_old_1")
        .get()
    );
    await assertFails(
      outsiderDb
        .collection("households")
        .doc(HOUSEHOLD_ID)
        .collection("expenses")
        .doc("exp_intrude")
        .set(
          baseExpenseDoc({
            memberUids: [OUTSIDER_UID],
            createdByUid: OUTSIDER_UID,
          })
        )
    );
    await assertFails(
      outsiderDb.collection("households").doc(HOUSEHOLD_ID).update({
        name: "Hacked House",
        updatedAt: pastDate(500),
      })
    );
  });

  it("allows roommate to toggle Rent+Electricity when allowed, and blocks when homeowner disables it", async () => {
    await seedHouseholdWithRoommate();
    const ownerDb = testEnv.authenticatedContext(HOMEOWNER_UID).firestore();
    const roommateDb = testEnv.authenticatedContext(ROOMMATE_UID).firestore();

    await assertSucceeds(
      roommateDb.collection("households").doc(HOUSEHOLD_ID).update({
        rentIncludesElectricity: false,
        fixedRentCents: 95000,
        updatedAt: pastDate(500),
      })
    );

    // Roommate cannot rename house
    await assertFails(
      roommateDb.collection("households").doc(HOUSEHOLD_ID).update({
        name: "Roommate Renamed",
        updatedAt: pastDate(400),
      })
    );

    // Homeowner locks rent split toggle
    await assertSucceeds(
      ownerDb.collection("households").doc(HOUSEHOLD_ID).update({
        allowRoommatesRentSplit: false,
        updatedAt: pastDate(300),
      })
    );

    // Now roommate is blocked from toggling it
    await assertFails(
      roommateDb.collection("households").doc(HOUSEHOLD_ID).update({
        rentIncludesElectricity: true,
        fixedRentCents: 93500,
        updatedAt: pastDate(200),
      })
    );
  });

  it("allows homeowner to kick a roommate and immediately revokes kicked roommate access", async () => {
    await seedHouseholdWithRoommate();
    const ownerDb = testEnv.authenticatedContext(HOMEOWNER_UID).firestore();
    const roommateDb = testEnv.authenticatedContext(ROOMMATE_UID).firestore();

    // Roommate cannot kick homeowner
    await assertFails(
      roommateDb.collection("households").doc(HOUSEHOLD_ID).update({
        memberUids: [ROOMMATE_UID],
        members: {
          [ROOMMATE_UID]: {
            name: "Alif",
            avatarColorHex: "#0284C7",
            openingBalanceCents: 0,
            linkedUid: ROOMMATE_UID,
          },
        },
        updatedAt: pastDate(500),
      })
    );

    // Homeowner kicks roommate
    await assertSucceeds(
      ownerDb.collection("households").doc(HOUSEHOLD_ID).update({
        memberUids: [HOMEOWNER_UID],
        members: {
          [HOMEOWNER_UID]: {
            name: "Sajib",
            avatarColorHex: "#059669",
            openingBalanceCents: 0,
            linkedUid: HOMEOWNER_UID,
          },
        },
        updatedAt: pastDate(400),
      })
    );

    // Kicked roommate immediately loses access to expenses
    await assertFails(
      roommateDb.collection("households").doc(HOUSEHOLD_ID).collection("expenses").get()
    );
    await assertFails(
      roommateDb
        .collection("households")
        .doc(HOUSEHOLD_ID)
        .collection("expenses")
        .doc("exp_after_kick")
        .set(
          baseExpenseDoc({
            memberUids: [HOMEOWNER_UID, ROOMMATE_UID],
            createdByUid: ROOMMATE_UID,
          })
        )
    );
  });

  it("allows signed-in roommate to leave permanently and homeowner to delete house permanently", async () => {
    await seedHouseholdWithRoommate();
    const ownerDb = testEnv.authenticatedContext(HOMEOWNER_UID).firestore();
    const roommateDb = testEnv.authenticatedContext(ROOMMATE_UID).firestore();

    // Roommate cannot delete the house
    await assertFails(roommateDb.collection("households").doc(HOUSEHOLD_ID).delete());

    // Roommate leaves permanently
    await assertSucceeds(
      roommateDb.collection("households").doc(HOUSEHOLD_ID).update({
        memberUids: [HOMEOWNER_UID],
        members: {
          [HOMEOWNER_UID]: {
            name: "Sajib",
            avatarColorHex: "#059669",
            openingBalanceCents: 0,
            linkedUid: HOMEOWNER_UID,
          },
        },
        updatedAt: pastDate(400),
      })
    );

    // Homeowner deletes house + invite code
    const batch = ownerDb.batch();
    batch.delete(ownerDb.collection("inviteCodes").doc(INVITE_CODE));
    batch.delete(ownerDb.collection("households").doc(HOUSEHOLD_ID));
    await assertSucceeds(batch.commit());
  });
});
