import { test, before, after } from "node:test";
import fs from "node:fs";
import {
  initializeTestEnvironment,
  assertSucceeds,
  assertFails,
} from "@firebase/rules-unit-testing";

const PROJECT_ID = "assist-auto-rules-test";
const DB_ID = "ai-studio-android-assistau-f248abb6-07e9-4a2c-8118-aca1858b9196";

let testEnv;

before(async () => {
  testEnv = await initializeTestEnvironment({
    projectId: PROJECT_ID,
    firestore: {
      databaseId: DB_ID,
      rules: fs.readFileSync("firestore.rules", "utf8"),
    },
  });
});

after(async () => {
  await testEnv?.cleanup();
});

test("unauthenticated access is denied", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore(DB_ID);
  await assertFails(unauthDb.collection("users").doc("u1").get());
  await assertFails(unauthDb.collection("appConfig").doc("global").get());
});

test("owner can create user profile with user role, but cannot escalate to admin", async () => {
  const aliceDb = testEnv.authenticatedContext("alice", { email: "alice@example.com", email_verified: true }).firestore(DB_ID);
  const ts = new Date(Date.now() - 1000);
  await assertSucceeds(
    aliceDb.collection("users").doc("alice").set({
      userId: "alice",
      displayName: "Alice",
      email: "alice@example.com",
      photoUrl: "",
      role: "user",
      masterAutoReplyEnabled: false,
      aiConsentAccepted: false,
      themeMode: "DARK",
      dailyRequestsUsed: 0,
      monthlyRequestsUsed: 0,
      suspended: false,
      createdAt: ts,
      updatedAt: ts,
    })
  );

  await assertFails(
    aliceDb.collection("users").doc("alice").update({
      role: "admin",
      updatedAt: new Date(Date.now() - 500),
    })
  );
});

test("cross-user reads and writes are denied", async () => {
  const bobDb = testEnv.authenticatedContext("bob", { email: "bob@example.com", email_verified: true }).firestore(DB_ID);
  await assertFails(bobDb.collection("users").doc("alice").get());
  await assertFails(bobDb.collection("users").doc("alice").collection("appConfigs").doc("whatsapp_messenger").get());
  await assertFails(bobDb.collection("appConfig").doc("global").set({
    globalAutomationEnabled: false,
    messengerFeatureEnabled: true,
    businessFeatureEnabled: true,
    globalGroupPolicyEnabled: false,
    emergencyPause: true,
    geminiProvider: "Firebase AI Logic (Gemini)",
    activeModel: "gemini-4-hydrogen",
    dailyQuotaPerUser: 100,
    monthlyQuotaPerUser: 2000,
    rateLimitPerMinute: 15,
    maintenanceMode: false,
    updatedAt: new Date(Date.now() - 500),
  }));
});

test("verified admin custom claim can update global config", async () => {
  const adminDb = testEnv.authenticatedContext("admin1", {
    email: "admin@assistauto.app",
    email_verified: true,
    admin: true,
  }).firestore(DB_ID);

  await assertSucceeds(
    adminDb.collection("appConfig").doc("global").set({
      globalAutomationEnabled: true,
      messengerFeatureEnabled: true,
      businessFeatureEnabled: true,
      globalGroupPolicyEnabled: false,
      emergencyPause: false,
      geminiProvider: "Firebase AI Logic (Gemini)",
      activeModel: "gemini-4-hydrogen",
      dailyQuotaPerUser: 100,
      monthlyQuotaPerUser: 2000,
      rateLimitPerMinute: 15,
      maintenanceMode: false,
      updatedAt: new Date(Date.now() - 500),
    })
  );
});
