const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice123";
const BOB_UID = "bob456";
const CHARLIE_UID = "charlie789";
const CHAT_AB = `${ALICE_UID}_${BOB_UID}`; // alice123 < bob456

const [emulatorHost, emulatorPortStr] = (
  process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085"
).split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

function pastDate(offsetMs = 2000) {
  return new Date(Date.now() - offsetMs);
}

function futureDate(offsetMs = 60000) {
  return new Date(Date.now() + offsetMs);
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

test("Unauthenticated users are denied across all collections", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).get());
  await assertFails(unauthDb.collection("publicProfiles").doc(ALICE_UID).get());
  await assertFails(unauthDb.collection("usernames").doc("alice_k").get());
  await assertFails(unauthDb.collection("phoneLookups").doc("p_254712345678").get());
  await assertFails(unauthDb.collection("chats").where("participants", "array-contains", ALICE_UID).get());
  await assertFails(unauthDb.collection("chats").doc(CHAT_AB).collection("messages").get());
});

test("Private /users enforces strict owner-only access and no listing", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const now = pastDate();

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).set({
      userId: ALICE_UID,
      username: "alice_k",
      displayName: "Alice",
      email: "alice@example.com",
      phoneNumber: "+254712345678",
      showOnlineStatus: true,
      createdAt: now,
      updatedAt: now,
    })
  );

  // Owner read & valid partial update
  await assertSucceeds(aliceDb.collection("users").doc(ALICE_UID).get());
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).update({
      displayName: "Alice K",
      showOnlineStatus: false,
      updatedAt: pastDate(500),
    })
  );

  // Cross-user read/update & blanket list denied (PII protection)
  await assertFails(bobDb.collection("users").doc(ALICE_UID).get());
  await assertFails(bobDb.collection("users").doc(ALICE_UID).update({ displayName: "Hacked" }));
  await assertFails(aliceDb.collection("users").get());

  // Reject ghost field, invalid phone, immutable createdAt change, future timestamp
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      isAdmin: true,
      updatedAt: pastDate(500),
    })
  );
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      phoneNumber: "not-a-phone",
      updatedAt: pastDate(500),
    })
  );
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      createdAt: pastDate(100),
      updatedAt: pastDate(100),
    })
  );
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      displayName: "Future",
      updatedAt: futureDate(),
    })
  );
});

test("Public profiles allow direct get, block list scraping, and restrict writes to owner", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const now = pastDate();

  await assertSucceeds(
    aliceDb.collection("publicProfiles").doc(ALICE_UID).set({
      userId: ALICE_UID,
      username: "alice_k",
      displayName: "Alice",
      online: true,
      showOnlineStatus: true,
      lastSeenAt: now,
      updatedAt: now,
    })
  );

  // Signed-in peer can fetch directly, cannot list all, cannot update
  await assertSucceeds(bobDb.collection("publicProfiles").doc(ALICE_UID).get());
  await assertFails(bobDb.collection("publicProfiles").get());
  await assertFails(
    bobDb.collection("publicProfiles").doc(ALICE_UID).update({ online: false, updatedAt: now })
  );

  // Owner presence update succeeds
  await assertSucceeds(
    aliceDb.collection("publicProfiles").doc(ALICE_UID).update({
      online: false,
      lastSeenAt: pastDate(400),
      updatedAt: pastDate(400),
    })
  );

  // PII field rejected on public profile
  await assertFails(
    aliceDb.collection("publicProfiles").doc(ALICE_UID).update({
      phoneNumber: "+254712345678",
      updatedAt: pastDate(300),
    })
  );
});

test("Username and phone lookup documents enforce uniqueness and owner-only release", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const now = pastDate();

  await assertSucceeds(
    aliceDb.collection("usernames").doc("alice_k").set({
      userId: ALICE_UID,
      username: "alice_k",
      createdAt: now,
    })
  );
  await assertSucceeds(
    aliceDb.collection("phoneLookups").doc("p_254712345678").set({
      userId: ALICE_UID,
      phoneKey: "p_254712345678",
      createdAt: now,
    })
  );

  // Bob can look up exact username/phone but cannot list, overwrite, or delete Alice's claim
  await assertSucceeds(bobDb.collection("usernames").doc("alice_k").get());
  await assertSucceeds(bobDb.collection("phoneLookups").doc("p_254712345678").get());
  await assertFails(bobDb.collection("usernames").get());
  await assertFails(bobDb.collection("phoneLookups").get());
  await assertFails(
    bobDb.collection("usernames").doc("alice_k").set({
      userId: BOB_UID,
      username: "alice_k",
      createdAt: pastDate(500),
    })
  );
  await assertFails(bobDb.collection("usernames").doc("alice_k").delete());
  await assertFails(bobDb.collection("phoneLookups").doc("p_254712345678").delete());

  // Invalid uppercase username rejected
  await assertFails(
    bobDb.collection("usernames").doc("Bob_Upper").set({
      userId: BOB_UID,
      username: "Bob_Upper",
      createdAt: now,
    })
  );

  // Owner can release own username and phone lookup
  await assertSucceeds(aliceDb.collection("usernames").doc("alice_k").delete());
  await assertSucceeds(aliceDb.collection("phoneLookups").doc("p_254712345678").delete());
});

test("Chats enforce sorted deterministic IDs, participant isolation, unread increments, typing, and message deletion", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const charlieDb = testEnv.authenticatedContext(CHARLIE_UID).firestore();
  const now = pastDate(5000);

  // Non-existent chat get allowed only if caller UID is part of chatId
  await assertSucceeds(aliceDb.collection("chats").doc(CHAT_AB).get());
  await assertFails(charlieDb.collection("chats").doc(CHAT_AB).get());

  // Unsorted chat ID rejected
  await assertFails(
    aliceDb.collection("chats").doc(`${BOB_UID}_${ALICE_UID}`).set({
      participants: [BOB_UID, ALICE_UID],
      lastMessage: "",
      lastSenderId: "",
      lastMessageId: "",
      unreadCounts: { [ALICE_UID]: 0, [BOB_UID]: 0 },
      createdAt: now,
      updatedAt: now,
    })
  );

  // Valid deterministic room creation
  await assertSucceeds(
    aliceDb.collection("chats").doc(CHAT_AB).set({
      participants: [ALICE_UID, BOB_UID],
      lastMessage: "",
      lastSenderId: "",
      lastMessageId: "",
      unreadCounts: { [ALICE_UID]: 0, [BOB_UID]: 0 },
      createdAt: now,
      updatedAt: now,
    })
  );

  // Filtered inbox list query matches Kotlin repository
  await assertSucceeds(
    aliceDb.collection("chats").where("participants", "array-contains", ALICE_UID).get()
  );
  await assertSucceeds(
    bobDb.collection("chats").where("participants", "array-contains", BOB_UID).get()
  );
  // Unfiltered list query denied
  await assertFails(aliceDb.collection("chats").get());
  await assertFails(charlieDb.collection("chats").doc(CHAT_AB).get());

  // Alice sends message + updates chat preview + increments Bob unread count
  const msgRef = aliceDb.collection("chats").doc(CHAT_AB).collection("messages").doc("msg1");
  await assertSucceeds(
    msgRef.set({
      senderId: ALICE_UID,
      participants: [ALICE_UID, BOB_UID],
      text: "Hey Bob, are you free?",
      createdAt: pastDate(3000),
    })
  );
  await assertSucceeds(
    aliceDb.collection("chats").doc(CHAT_AB).update({
      lastMessage: "Hey Bob, are you free?",
      lastSenderId: ALICE_UID,
      lastMessageId: "msg1",
      [`unreadCounts.${ALICE_UID}`]: 0,
      [`unreadCounts.${BOB_UID}`]: 1,
      updatedAt: pastDate(3000),
    })
  );

  // Alice cannot update Bob's typing key
  await assertFails(
    aliceDb.collection("chats").doc(CHAT_AB).update({
      [`typingBy.${BOB_UID}`]: pastDate(1000),
    })
  );

  // Alice can update her own typing key
  await assertSucceeds(
    aliceDb.collection("chats").doc(CHAT_AB).update({
      [`typingBy.${ALICE_UID}`]: pastDate(1000),
    })
  );

  // Bob reads messages with participants filter (matches Kotlin query)
  await assertSucceeds(
    bobDb
      .collection("chats")
      .doc(CHAT_AB)
      .collection("messages")
      .where("participants", "array-contains", BOB_UID)
      .get()
  );
  // Charlie denied direct message read and unfiltered list
  await assertFails(
    charlieDb
      .collection("chats")
      .doc(CHAT_AB)
      .collection("messages")
      .doc("msg1")
      .get()
  );
  await assertFails(
    charlieDb
      .collection("chats")
      .doc(CHAT_AB)
      .collection("messages")
      .get()
  );
  // Bob marks chat read (resets own unread count & records lastReadBy)
  await assertSucceeds(
    bobDb.collection("chats").doc(CHAT_AB).update({
      [`unreadCounts.${BOB_UID}`]: 0,
      [`lastReadBy.${BOB_UID}`]: pastDate(500),
    })
  );

  // Bob cannot delete Alice's message; Alice can delete her own message
  await assertFails(
    bobDb.collection("chats").doc(CHAT_AB).collection("messages").doc("msg1").delete()
  );
  await assertSucceeds(
    aliceDb.collection("chats").doc(CHAT_AB).collection("messages").doc("msg1").delete()
  );

  // Alice updates preview after deleting her latest message
  await assertSucceeds(
    aliceDb.collection("chats").doc(CHAT_AB).update({
      lastMessage: "",
      lastSenderId: "",
      lastMessageId: "",
      updatedAt: pastDate(200),
    })
  );

  // Messages are immutable (no update allowed)
  const msg2Ref = bobDb.collection("chats").doc(CHAT_AB).collection("messages").doc("msg2");
  await assertSucceeds(
    msg2Ref.set({
      senderId: BOB_UID,
      participants: [ALICE_UID, BOB_UID],
      text: "Immutable test",
      createdAt: pastDate(1000),
    })
  );
  await assertFails(msg2Ref.update({ text: "Tampered" }));
});
