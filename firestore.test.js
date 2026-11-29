const test = require("node:test");
const assert = require("node:assert/strict");
const fs = require("node:fs");
const {
  initializeTestEnvironment,
  assertSucceeds,
  assertFails,
} = require("@firebase/rules-unit-testing");

const PROJECT_ID = "demo-no-project";
const DATABASE_ID = "ai-studio-android-roomledg-208e9ad8-f784-4e25-a11b-514726d61cb9";
const HOMEOWNER_UID = "user_homeowner_sajib";
const OUTSIDER_UID = "user_outsider_999";
const HOUSEHOLD_ID = "hh_marfa_2026_secret";
const HOMEOWNER_CODE = "MARFA924";
const WRONG_CODE = "WRONG999";
const ROOMMATE_ALIF_ID = "rm_alif_01";
const ROOMMATE_MOUDUD_ID = "rm_moudud_02";

let testEnv;

function pastTime() {
  return new Date(Date.now() - 1500);
}

test.before(async () => {
  testEnv = await initializeTestEnvironment({
    projectId: PROJECT_ID,
    firestore: {
      host: "127.0.0.1",
      port: 8085,
      rules: fs.readFileSync("firestore.rules", "utf8"),
    },
  });
});

test.after(async () => {
  if (testEnv) {
    await testEnv.cleanup();
  }
});

test.beforeEach(async () => {
  await testEnv.clearFirestore();
});

test("1. Homeowner signs in, creates household, homeowner code, and fixed bills", async () => {
  const homeownerDb = testEnv.authenticatedContext(HOMEOWNER_UID).firestore(DATABASE_ID);

  await assertSucceeds(
    homeownerDb.collection("users").doc(HOMEOWNER_UID).set({
      userId: HOMEOWNER_UID,
      displayName: "Sajib",
      email: "sajib@example.com",
      notificationsEnabled: true,
      createdAt: pastTime(),
      updatedAt: pastTime(),
    })
  );

  const batch = homeownerDb.batch();
  batch.set(homeownerDb.collection("households").doc(HOUSEHOLD_ID), {
    name: "MARFA",
    inviteCode: HOMEOWNER_CODE,
    currencySymbol: "$",
    memberUids: [HOMEOWNER_UID],
    members: {
      [HOMEOWNER_UID]: { name: "Sajib", avatarColorHex: "#059669", openingBalanceCents: 0, linkedUid: HOMEOWNER_UID },
      [ROOMMATE_ALIF_ID]: { name: "Alif", avatarColorHex: "#0284C7", openingBalanceCents: 0, linkedUid: "" },
    },
    createdByUid: HOMEOWNER_UID,
    createdAt: pastTime(),
    updatedAt: pastTime(),
  });
  batch.set(homeownerDb.collection("inviteCodes").doc(HOMEOWNER_CODE), {
    code: HOMEOWNER_CODE,
    householdId: HOUSEHOLD_ID,
    householdName: "MARFA",
    createdByUid: HOMEOWNER_UID,
    createdAt: pastTime(),
  });
  await assertSucceeds(batch.commit());

  // Seed fixed bills with accessCode
  await assertSucceeds(
    homeownerDb
      .collection("households")
      .doc(HOUSEHOLD_ID)
      .collection("recurringBills")
      .doc("fixed_house_rent")
      .set({
        title: "House Rent",
        category: "HOUSE_RENT",
        amountCents: 93500,
        frequency: "MONTHLY",
        dueDayOfMonth: 1,
        paidByMemberId: HOMEOWNER_UID,
        splitType: "EQUAL",
        splits: { [HOMEOWNER_UID]: 46750, [ROOMMATE_ALIF_ID]: 46750 },
        autoPost: true,
        active: true,
        accessCode: HOMEOWNER_CODE,
        memberUids: [HOMEOWNER_UID],
        createdByUid: HOMEOWNER_UID,
        createdAt: pastTime(),
        updatedAt: pastTime(),
      })
  );
});

test("2. Roommate (NO signup/auth) joins using Homeowner Code + Username, adds expense & receipt, and reads live ledger", async () => {
  const homeownerDb = testEnv.authenticatedContext(HOMEOWNER_UID).firestore(DATABASE_ID);
  const roommateDb = testEnv.unauthenticatedContext().firestore(DATABASE_ID);

  // Homeowner creates household + invite code
  const setup = homeownerDb.batch();
  setup.set(homeownerDb.collection("households").doc(HOUSEHOLD_ID), {
    name: "MARFA",
    inviteCode: HOMEOWNER_CODE,
    currencySymbol: "$",
    memberUids: [HOMEOWNER_UID],
    members: {
      [HOMEOWNER_UID]: { name: "Sajib", avatarColorHex: "#059669", openingBalanceCents: 0, linkedUid: HOMEOWNER_UID },
    },
    createdByUid: HOMEOWNER_UID,
    createdAt: pastTime(),
    updatedAt: pastTime(),
  });
  setup.set(homeownerDb.collection("inviteCodes").doc(HOMEOWNER_CODE), {
    code: HOMEOWNER_CODE,
    householdId: HOUSEHOLD_ID,
    householdName: "MARFA",
    createdByUid: HOMEOWNER_UID,
    createdAt: pastTime(),
  });
  await assertSucceeds(setup.commit());

  // Roommate looks up exact Homeowner Code (no login!)
  const codeSnap = await assertSucceeds(roommateDb.collection("inviteCodes").doc(HOMEOWNER_CODE).get());
  assert.equal(codeSnap.data().householdId, HOUSEHOLD_ID);

  // Roommate fetches household and registers username Moudud (strictly additive)
  await assertSucceeds(roommateDb.collection("households").doc(HOUSEHOLD_ID).get());
  await assertSucceeds(
    roommateDb.collection("households").doc(HOUSEHOLD_ID).update({
      [`members.${ROOMMATE_MOUDUD_ID}`]: {
        name: "Moudud",
        avatarColorHex: "#7C3AED",
        openingBalanceCents: 0,
        linkedUid: "",
      },
      updatedAt: pastTime(),
    })
  );

  // Roommate logs a grocery expense + receipt with valid accessCode
  const expBatch = roommateDb.batch();
  expBatch.set(
    roommateDb.collection("households").doc(HOUSEHOLD_ID).collection("expenses").doc("exp_groceries_1"),
    {
      title: "HEB Grocery Run",
      merchant: "HEB",
      category: "FOOD_GROCERIES",
      monthKey: "2026-11",
      totalCents: 6000,
      paidByMemberId: ROOMMATE_MOUDUD_ID,
      splitType: "EQUAL",
      splits: { [HOMEOWNER_UID]: 3000, [ROOMMATE_MOUDUD_ID]: 3000 },
      hasReceipt: true,
      receiptDateLabel: "Nov 28, 2026",
      receiptTimeLabel: "5:45 PM",
      receiptLocationLabel: "Austin, TX",
      accessCode: HOMEOWNER_CODE,
      memberUids: [HOMEOWNER_UID],
      createdByUid: ROOMMATE_MOUDUD_ID,
      createdAt: pastTime(),
      updatedAt: pastTime(),
    }
  );
  expBatch.set(
    roommateDb.collection("households").doc(HOUSEHOLD_ID).collection("receipts").doc("exp_groceries_1"),
    {
      expenseId: "exp_groceries_1",
      imageBase64: "/9j/4AAQSkZJRg==",
      mimeType: "image/jpeg",
      accessCode: HOMEOWNER_CODE,
      memberUids: [HOMEOWNER_UID],
      uploadedByUid: ROOMMATE_MOUDUD_ID,
      createdAt: pastTime(),
    }
  );
  await assertSucceeds(expBatch.commit());

  // Roommate queries expenses scoped by accessCode
  const rmExpenses = await assertSucceeds(
    roommateDb
      .collection("households")
      .doc(HOUSEHOLD_ID)
      .collection("expenses")
      .where("accessCode", "==", HOMEOWNER_CODE)
      .get()
  );
  assert.equal(rmExpenses.size, 1);

  // Homeowner queries expenses scoped by memberUids and sees roommate's expense!
  const ownerExpenses = await assertSucceeds(
    homeownerDb
      .collection("households")
      .doc(HOUSEHOLD_ID)
      .collection("expenses")
      .where("memberUids", "array-contains", HOMEOWNER_UID)
      .get()
  );
  assert.equal(ownerExpenses.size, 1);

  // Roommate records settlement
  await assertSucceeds(
    roommateDb.collection("households").doc(HOUSEHOLD_ID).collection("settlements").doc("settle_1").set({
      fromMemberId: ROOMMATE_MOUDUD_ID,
      toMemberId: HOMEOWNER_UID,
      amountCents: 3000,
      monthKey: "2026-11",
      note: "Zelle",
      accessCode: HOMEOWNER_CODE,
      memberUids: [HOMEOWNER_UID],
      recordedByUid: ROOMMATE_MOUDUD_ID,
      createdAt: pastTime(),
    })
  );
});

test("3. Security isolation: unauthenticated outsiders & wrong codes are strictly blocked", async () => {
  const homeownerDb = testEnv.authenticatedContext(HOMEOWNER_UID).firestore(DATABASE_ID);
  const unauthDb = testEnv.unauthenticatedContext().firestore(DATABASE_ID);
  const outsiderDb = testEnv.authenticatedContext(OUTSIDER_UID).firestore(DATABASE_ID);

  await assertSucceeds(
    homeownerDb.collection("users").doc(HOMEOWNER_UID).set({
      userId: HOMEOWNER_UID,
      displayName: "Sajib",
      email: "sajib@example.com",
      notificationsEnabled: true,
      createdAt: pastTime(),
      updatedAt: pastTime(),
    })
  );

  const setup = homeownerDb.batch();
  setup.set(homeownerDb.collection("households").doc(HOUSEHOLD_ID), {
    name: "MARFA",
    inviteCode: HOMEOWNER_CODE,
    currencySymbol: "$",
    memberUids: [HOMEOWNER_UID],
    members: {
      [HOMEOWNER_UID]: { name: "Sajib", avatarColorHex: "#059669", openingBalanceCents: 0, linkedUid: HOMEOWNER_UID },
    },
    createdByUid: HOMEOWNER_UID,
    createdAt: pastTime(),
    updatedAt: pastTime(),
  });
  setup.set(homeownerDb.collection("inviteCodes").doc(HOMEOWNER_CODE), {
    code: HOMEOWNER_CODE,
    householdId: HOUSEHOLD_ID,
    householdName: "MARFA",
    createdByUid: HOMEOWNER_UID,
    createdAt: pastTime(),
  });
  await assertSucceeds(setup.commit());

  await assertSucceeds(
    homeownerDb.collection("households").doc(HOUSEHOLD_ID).collection("expenses").doc("exp_rent").set({
      title: "House Rent",
      merchant: "Landlord",
      category: "HOUSE_RENT",
      monthKey: "2026-11",
      totalCents: 93500,
      paidByMemberId: HOMEOWNER_UID,
      splitType: "EQUAL",
      splits: { [HOMEOWNER_UID]: 93500 },
      hasReceipt: false,
      accessCode: HOMEOWNER_CODE,
      memberUids: [HOMEOWNER_UID],
      createdByUid: HOMEOWNER_UID,
      createdAt: pastTime(),
      updatedAt: pastTime(),
    })
  );

  // Unauthenticated cannot read homeowner user profile
  await assertFails(unauthDb.collection("users").doc(HOMEOWNER_UID).get());
  await assertFails(outsiderDb.collection("users").doc(HOMEOWNER_UID).get());

  // Unauthenticated cannot list inviteCodes or households
  await assertFails(unauthDb.collection("inviteCodes").get());
  await assertFails(unauthDb.collection("households").get());

  // Unauthenticated cannot create or delete a household
  await assertFails(
    unauthDb.collection("households").doc("hh_fake").set({
      name: "Fake",
      inviteCode: "FAKE1234",
      currencySymbol: "$",
      memberUids: ["fake"],
      members: { fake: { name: "Fake", avatarColorHex: "#000", openingBalanceCents: 0, linkedUid: "" } },
      createdByUid: "fake",
      createdAt: pastTime(),
      updatedAt: pastTime(),
    })
  );
  await assertFails(unauthDb.collection("households").doc(HOUSEHOLD_ID).delete());

  // Unauthenticated cannot overwrite homeowner's member entry or rename household
  await assertFails(
    unauthDb.collection("households").doc(HOUSEHOLD_ID).update({
      name: "Hacked",
      updatedAt: pastTime(),
    })
  );
  await assertFails(
    unauthDb.collection("households").doc(HOUSEHOLD_ID).update({
      [`members.${HOMEOWNER_UID}.name`]: "Hijacked",
      updatedAt: pastTime(),
    })
  );

  // Unauthenticated cannot list expenses without accessCode or with wrong accessCode
  await assertFails(unauthDb.collection("households").doc(HOUSEHOLD_ID).collection("expenses").get());
  await assertFails(
    unauthDb
      .collection("households")
      .doc(HOUSEHOLD_ID)
      .collection("expenses")
      .where("accessCode", "==", WRONG_CODE)
      .get()
  );

  // Unauthenticated cannot write an expense with wrong accessCode or unregistered actor
  await assertFails(
    unauthDb.collection("households").doc(HOUSEHOLD_ID).collection("expenses").doc("exp_bad").set({
      title: "Bad",
      merchant: "",
      category: "OTHER",
      monthKey: "2026-11",
      totalCents: 100,
      paidByMemberId: "unregistered_user",
      splitType: "EQUAL",
      splits: { [HOMEOWNER_UID]: 100 },
      hasReceipt: false,
      accessCode: HOMEOWNER_CODE,
      memberUids: [HOMEOWNER_UID],
      createdByUid: "unregistered_user",
      createdAt: pastTime(),
      updatedAt: pastTime(),
    })
  );

  // Signed-in outsider cannot read homeowner's household or expenses (existing or non-existent)
  await assertFails(outsiderDb.collection("households").doc(HOUSEHOLD_ID).get());
  await assertFails(
    outsiderDb.collection("households").doc(HOUSEHOLD_ID).collection("expenses").doc("exp_rent").get()
  );
  await assertFails(
    outsiderDb.collection("households").doc(HOUSEHOLD_ID).collection("expenses").doc("rb_nonexistent_2026_11").get()
  );
});

test("4. Posting recurring bills (House Rent & Internet) and changing monthly auto-add day succeeds", async () => {
  const homeownerDb = testEnv.authenticatedContext(HOMEOWNER_UID).firestore(DATABASE_ID);

  const setup = homeownerDb.batch();
  setup.set(homeownerDb.collection("households").doc(HOUSEHOLD_ID), {
    name: "MARFA",
    inviteCode: HOMEOWNER_CODE,
    currencySymbol: "$",
    memberUids: [HOMEOWNER_UID],
    members: {
      [HOMEOWNER_UID]: { name: "Sajib", avatarColorHex: "#059669", openingBalanceCents: 0, linkedUid: HOMEOWNER_UID },
      [ROOMMATE_ALIF_ID]: { name: "Alif", avatarColorHex: "#0284C7", openingBalanceCents: 0, linkedUid: "" },
    },
    createdByUid: HOMEOWNER_UID,
    createdAt: pastTime(),
    updatedAt: pastTime(),
  });
  setup.set(homeownerDb.collection("inviteCodes").doc(HOMEOWNER_CODE), {
    code: HOMEOWNER_CODE,
    householdId: HOUSEHOLD_ID,
    householdName: "MARFA",
    createdByUid: HOMEOWNER_UID,
    createdAt: pastTime(),
  });
  await assertSucceeds(setup.commit());

  const hhRef = homeownerDb.collection("households").doc(HOUSEHOLD_ID);
  const rentBillRef = hhRef.collection("recurringBills").doc("fixed_house_rent");
  await assertSucceeds(
    rentBillRef.set({
      title: "House Rent",
      category: "HOUSE_RENT",
      amountCents: 93500,
      frequency: "MONTHLY",
      dueDayOfMonth: 1,
      paidByMemberId: HOMEOWNER_UID,
      splitType: "EQUAL",
      splits: { [HOMEOWNER_UID]: 46750, [ROOMMATE_ALIF_ID]: 46750 },
      autoPost: true,
      active: true,
      accessCode: HOMEOWNER_CODE,
      memberUids: [HOMEOWNER_UID],
      createdByUid: HOMEOWNER_UID,
      createdAt: pastTime(),
      updatedAt: pastTime(),
    })
  );

  // Checking non-existent posted expense doc succeeds for homeowner
  const postedExpRef = hhRef.collection("expenses").doc("rb_fixed_house_rent_2026_11");
  const snap = await assertSucceeds(postedExpRef.get());
  assert.equal(snap.exists, false);

  // Posting the recurring bill + updating lastPostedPeriodKey in one batch succeeds
  const postBatch = homeownerDb.batch();
  postBatch.set(postedExpRef, {
    title: "House Rent",
    merchant: "Recurring Bill",
    category: "HOUSE_RENT",
    monthKey: "2026-11",
    totalCents: 93500,
    paidByMemberId: HOMEOWNER_UID,
    splitType: "EQUAL",
    splits: { [HOMEOWNER_UID]: 46750, [ROOMMATE_ALIF_ID]: 46750 },
    note: "Auto-split (Monthly)",
    hasReceipt: false,
    recurringBillId: "fixed_house_rent",
    billingPeriodKey: "2026-11",
    accessCode: HOMEOWNER_CODE,
    memberUids: [HOMEOWNER_UID],
    createdByUid: HOMEOWNER_UID,
    createdAt: pastTime(),
    updatedAt: pastTime(),
  });
  postBatch.update(rentBillRef, {
    lastPostedPeriodKey: "2026-11",
    updatedAt: pastTime(),
  });
  await assertSucceeds(postBatch.commit());

  // Updating monthly auto-add day (e.g., to 5th of the month) succeeds
  await assertSucceeds(
    rentBillRef.update({
      dueDayOfMonth: 5,
      updatedAt: pastTime(),
    })
  );
});

test("5. Rent + Electricity auto-split rule settings work for homeowner and roommates when enabled", async () => {
  const homeownerDb = testEnv.authenticatedContext(HOMEOWNER_UID).firestore(DATABASE_ID);
  const roommateDb = testEnv.unauthenticatedContext().firestore(DATABASE_ID);

  const setup = homeownerDb.batch();
  setup.set(homeownerDb.collection("households").doc(HOUSEHOLD_ID), {
    name: "MARFA",
    inviteCode: HOMEOWNER_CODE,
    currencySymbol: "$",
    memberUids: [HOMEOWNER_UID],
    members: {
      [HOMEOWNER_UID]: { name: "Sajib", avatarColorHex: "#059669", openingBalanceCents: 0, linkedUid: HOMEOWNER_UID },
      [ROOMMATE_ALIF_ID]: { name: "Alif", avatarColorHex: "#0284C7", openingBalanceCents: 0, linkedUid: "" },
    },
    rentIncludesElectricity: true,
    fixedRentCents: 93500,
    allowRoommatesRentSplit: true,
    createdByUid: HOMEOWNER_UID,
    createdAt: pastTime(),
    updatedAt: pastTime(),
  });
  setup.set(homeownerDb.collection("inviteCodes").doc(HOMEOWNER_CODE), {
    code: HOMEOWNER_CODE,
    householdId: HOUSEHOLD_ID,
    householdName: "MARFA",
    createdByUid: HOMEOWNER_UID,
    createdAt: pastTime(),
  });
  await assertSucceeds(setup.commit());

  const hhRefOwner = homeownerDb.collection("households").doc(HOUSEHOLD_ID);
  const hhRefRoommate = roommateDb.collection("households").doc(HOUSEHOLD_ID);

  // Roommate can adjust fixedRentCents & rentIncludesElectricity when allowRoommatesRentSplit == true
  await assertSucceeds(
    hhRefRoommate.update({
      rentIncludesElectricity: true,
      fixedRentCents: 95000,
      updatedAt: pastTime(),
    })
  );

  // Roommate cannot modify allowRoommatesRentSplit itself
  await assertFails(
    hhRefRoommate.update({
      allowRoommatesRentSplit: false,
      updatedAt: pastTime(),
    })
  );

  // Homeowner disables roommate access to Rent + Electricity rule
  await assertSucceeds(
    hhRefOwner.update({
      allowRoommatesRentSplit: false,
      fixedRentCents: 93500,
      updatedAt: pastTime(),
    })
  );

  // Roommate is now blocked from changing fixedRentCents
  await assertFails(
    hhRefRoommate.update({
      fixedRentCents: 96000,
      updatedAt: pastTime(),
    })
  );
});

test("6. Homeowner kick, roommate permanent leave, signed-in leave, and permanent house deletion", async () => {
  const homeownerDb = testEnv.authenticatedContext(HOMEOWNER_UID).firestore(DATABASE_ID);
  const roommateDb = testEnv.unauthenticatedContext().firestore(DATABASE_ID);
  const signedInMemberUid = "user_member_signed_in_03";
  const signedInMemberDb = testEnv.authenticatedContext(signedInMemberUid).firestore(DATABASE_ID);

  const ownerProfile = {
    name: "Sajib",
    avatarColorHex: "#111318",
    openingBalanceCents: 0,
    linkedUid: HOMEOWNER_UID,
  };
  const alifProfile = {
    name: "Alif",
    avatarColorHex: "#374151",
    openingBalanceCents: 0,
    linkedUid: "",
  };
  const moududProfile = {
    name: "Moudud",
    avatarColorHex: "#4B5563",
    openingBalanceCents: 0,
    linkedUid: "",
  };
  const signedInProfile = {
    name: "Nadia",
    avatarColorHex: "#1F2937",
    openingBalanceCents: 0,
    linkedUid: signedInMemberUid,
  };

  const setup = homeownerDb.batch();
  setup.set(homeownerDb.collection("users").doc(HOMEOWNER_UID), {
    userId: HOMEOWNER_UID,
    displayName: "Sajib",
    email: "sajib@example.com",
    householdId: HOUSEHOLD_ID,
    notificationsEnabled: true,
    createdAt: pastTime(),
    updatedAt: pastTime(),
  });
  setup.set(homeownerDb.collection("households").doc(HOUSEHOLD_ID), {
    name: "MARFA",
    inviteCode: HOMEOWNER_CODE,
    currencySymbol: "$",
    memberUids: [HOMEOWNER_UID],
    members: {
      [HOMEOWNER_UID]: ownerProfile,
      [ROOMMATE_ALIF_ID]: alifProfile,
      [ROOMMATE_MOUDUD_ID]: moududProfile,
    },
    createdByUid: HOMEOWNER_UID,
    createdAt: pastTime(),
    updatedAt: pastTime(),
  });
  setup.set(homeownerDb.collection("inviteCodes").doc(HOMEOWNER_CODE), {
    code: HOMEOWNER_CODE,
    householdId: HOUSEHOLD_ID,
    householdName: "MARFA",
    createdByUid: HOMEOWNER_UID,
    createdAt: pastTime(),
  });
  await assertSucceeds(setup.commit());

  const hhRefOwner = homeownerDb.collection("households").doc(HOUSEHOLD_ID);
  const hhRefRoommate = roommateDb.collection("households").doc(HOUSEHOLD_ID);
  const hhRefSignedIn = signedInMemberDb.collection("households").doc(HOUSEHOLD_ID);

  // Signed-in non-owner joins via Action 3
  await assertSucceeds(
    hhRefSignedIn.update({
      memberUids: [HOMEOWNER_UID, signedInMemberUid],
      members: {
        [HOMEOWNER_UID]: ownerProfile,
        [ROOMMATE_ALIF_ID]: alifProfile,
        [ROOMMATE_MOUDUD_ID]: moududProfile,
        [signedInMemberUid]: signedInProfile,
      },
      updatedAt: pastTime(),
    })
  );

  // Roommate CANNOT remove homeowner
  await assertFails(
    hhRefRoommate.update({
      members: {
        [ROOMMATE_ALIF_ID]: alifProfile,
        [ROOMMATE_MOUDUD_ID]: moududProfile,
        [signedInMemberUid]: signedInProfile,
      },
      updatedAt: pastTime(),
    })
  );

  // Roommate CANNOT bulk-remove 2 roommates at once
  await assertFails(
    hhRefRoommate.update({
      members: {
        [HOMEOWNER_UID]: ownerProfile,
        [signedInMemberUid]: signedInProfile,
      },
      updatedAt: pastTime(),
    })
  );

  // Roommate permanently leaves (removes strictly 1 non-owner slot: Alif)
  await assertSucceeds(
    hhRefRoommate.update({
      members: {
        [HOMEOWNER_UID]: ownerProfile,
        [ROOMMATE_MOUDUD_ID]: moududProfile,
        [signedInMemberUid]: signedInProfile,
      },
      updatedAt: pastTime(),
    })
  );

  // Homeowner CANNOT remove themselves from members
  await assertFails(
    hhRefOwner.update({
      members: {
        [ROOMMATE_MOUDUD_ID]: moududProfile,
        [signedInMemberUid]: signedInProfile,
      },
      updatedAt: pastTime(),
    })
  );

  // Homeowner kicks code-based roommate Moudud
  await assertSucceeds(
    hhRefOwner.update({
      members: {
        [HOMEOWNER_UID]: ownerProfile,
        [signedInMemberUid]: signedInProfile,
      },
      updatedAt: pastTime(),
    })
  );

  // Signed-in non-owner permanently leaves household (Action 7)
  await assertSucceeds(
    hhRefSignedIn.update({
      memberUids: [HOMEOWNER_UID],
      members: {
        [HOMEOWNER_UID]: ownerProfile,
      },
      updatedAt: pastTime(),
    })
  );

  // Non-owner CANNOT delete the household
  await assertFails(hhRefSignedIn.delete());
  await assertFails(hhRefRoommate.delete());

  // Homeowner permanently deletes household + invite code + clears users/{uid}.householdId
  const delBatch = homeownerDb.batch();
  delBatch.delete(homeownerDb.collection("inviteCodes").doc(HOMEOWNER_CODE));
  delBatch.delete(hhRefOwner);
  delBatch.update(homeownerDb.collection("users").doc(HOMEOWNER_UID), {
    householdId: null,
    updatedAt: pastTime(),
  });
  await assertSucceeds(delBatch.commit());
});


