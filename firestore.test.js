const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_123";
const BOB_UID = "bob_456";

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

test("Unauthenticated user cannot read or write any AUREL user collection", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  await assertFails(unauthDb.collection(`users/${ALICE_UID}/memories`).get());
  await assertFails(
    unauthDb.collection(`users/${ALICE_UID}/agendaItems`).doc("item1").set({
      userId: ALICE_UID,
      title: "Test",
      itemType: "TASK",
      scheduledAtEpochMs: 0,
      completed: false,
      priority: "NORMAL",
      createdAt: new Date(Date.now() - 1000),
      updatedAt: new Date(Date.now() - 1000),
    })
  );
});

test("Owner can create and partially update ButlerProfile, while immutable fields and ghost fields are rejected", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const now = new Date(Date.now() - 5000);
  const profileRef = aliceDb.collection(`users/${ALICE_UID}/butlerProfile`).doc("config");

  await assertSucceeds(
    profileRef.set({
      userId: ALICE_UID,
      butlerId: "AUR-842-9104-IT",
      userHonorific: "signore",
      voiceGender: "MALE",
      continuousListening: false,
      wakeWordEnabled: false,
      wakeWord: "Aurel",
      cityName: "Milano",
      latitude: 45.4642,
      longitude: 9.19,
      interests: ["Tecnologia e AI", "Economia"],
      memoryConsentGranted: true,
      createdAt: now,
      updatedAt: now,
    })
  );

  await assertSucceeds(
    profileRef.update({
      voiceGender: "FEMALE",
      cityName: "Roma",
      latitude: 41.9028,
      longitude: 12.4964,
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Reject immutable butlerId change
  await assertFails(
    profileRef.update({
      butlerId: "AUR-000-0000-XX",
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Reject ghost field on create
  await assertFails(
    aliceDb.collection(`users/${ALICE_UID}/butlerProfile`).doc("config2").set({
      userId: ALICE_UID,
      butlerId: "AUR-842-9104-IT",
      userHonorific: "signore",
      voiceGender: "MALE",
      continuousListening: false,
      wakeWordEnabled: false,
      wakeWord: "Aurel",
      cityName: "Milano",
      latitude: 45.4642,
      longitude: 9.19,
      interests: [],
      memoryConsentGranted: true,
      isAdmin: true,
      createdAt: now,
      updatedAt: now,
    })
  );
});

test("Owner can manage memories, agenda items, wake alarms, conversations, and briefings", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const now = new Date(Date.now() - 3000);

  await assertSucceeds(
    aliceDb.collection(`users/${ALICE_UID}/memories`).doc("mem1").set({
      userId: ALICE_UID,
      category: "PREFERENCE",
      content: "Preferisce briefing sintetici su finanza e intelligenza artificiale.",
      source: "USER",
      createdAt: now,
      updatedAt: now,
    })
  );

  await assertSucceeds(
    aliceDb.collection(`users/${ALICE_UID}/memories`).doc("mem1").update({
      content: "Preferisce briefing dettagliati alle 07:00.",
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  await assertSucceeds(
    aliceDb.collection(`users/${ALICE_UID}/agendaItems`).doc("ag1").set({
      userId: ALICE_UID,
      title: "Chiamare Marco",
      notes: "Confermare riunione del mercoledì",
      itemType: "REMINDER",
      scheduledAtEpochMs: 1796800000000,
      completed: false,
      priority: "HIGH",
      createdAt: now,
      updatedAt: now,
    })
  );

  await assertSucceeds(
    aliceDb.collection(`users/${ALICE_UID}/agendaItems`).doc("ag1").update({
      completed: true,
      updatedAt: new Date(Date.now() - 500),
    })
  );

  await assertSucceeds(
    aliceDb.collection(`users/${ALICE_UID}/wakeAlarms`).doc("morning").set({
      userId: ALICE_UID,
      label: "Risveglio Mattutino Aurel",
      hour: 7,
      minute: 0,
      daysOfWeek: ["MON", "TUE", "WED", "THU", "FRI"],
      enabled: true,
      voiceGender: "MALE",
      volumePercent: 85,
      wakeMode: "FULL_BRIEFING",
      autoBriefing: true,
      createdAt: now,
      updatedAt: now,
    })
  );

  await assertSucceeds(
    aliceDb.collection(`users/${ALICE_UID}/conversations`).doc("msg1").set({
      userId: ALICE_UID,
      role: "AUREL",
      text: "Buongiorno, signore. Ho preparato il riepilogo della sua giornata.",
      visualTopic: "Milano",
      visualCategory: "WEATHER",
      createdAtEpochMs: Date.now() - 1000,
      createdAt: now,
    })
  );

  await assertSucceeds(
    aliceDb.collection(`users/${ALICE_UID}/briefings`).doc("2026-12-08").set({
      userId: ALICE_UID,
      dateKey: "2026-12-08",
      greeting: "Buongiorno, signore.",
      summaryText: "Riepilogo mattutino verificato.",
      createdAt: now,
    })
  );

  // List queries succeed for owner
  await assertSucceeds(aliceDb.collection(`users/${ALICE_UID}/memories`).get());
  await assertSucceeds(aliceDb.collection(`users/${ALICE_UID}/agendaItems`).get());
  await assertSucceeds(aliceDb.collection(`users/${ALICE_UID}/wakeAlarms`).get());
  await assertSucceeds(aliceDb.collection(`users/${ALICE_UID}/conversations`).get());
});

test("Cross-user isolation: Bob cannot read or write Alice's collections", async () => {
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const now = new Date(Date.now() - 2000);

  await assertFails(bobDb.collection(`users/${ALICE_UID}/memories`).get());
  await assertFails(bobDb.collection(`users/${ALICE_UID}/butlerProfile`).doc("config").get());
  await assertFails(
    bobDb.collection(`users/${ALICE_UID}/agendaItems`).doc("hijack").set({
      userId: ALICE_UID,
      title: "Hijack",
      itemType: "TASK",
      scheduledAtEpochMs: 0,
      completed: false,
      priority: "HIGH",
      createdAt: now,
      updatedAt: now,
    })
  );
});

test("Future timestamp injection and @DocumentId id field are rejected", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const future = new Date(Date.now() + 120000);

  await assertFails(
    aliceDb.collection(`users/${ALICE_UID}/memories`).doc("mem_future").set({
      userId: ALICE_UID,
      category: "FACT",
      content: "Future timestamp",
      source: "USER",
      createdAt: future,
      updatedAt: future,
    })
  );

  await assertFails(
    aliceDb.collection(`users/${ALICE_UID}/agendaItems`).doc("ag_id").set({
      id: "ag_id",
      userId: ALICE_UID,
      title: "Should fail due to id field",
      itemType: "TASK",
      scheduledAtEpochMs: 0,
      completed: false,
      priority: "NORMAL",
      createdAt: new Date(Date.now() - 1000),
      updatedAt: new Date(Date.now() - 1000),
    })
  );
});

test("Owner can manage MARK AI leads, contacts, deals, campaigns, logs, and insights, with strict bounds & cross-user isolation", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const now = new Date(Date.now() - 2000);

  await assertSucceeds(
    aliceDb.collection(`users/${ALICE_UID}/markLeads`).doc("lead1").set({
      userId: ALICE_UID,
      companyName: "Ferrari S.p.A.",
      domain: "ferrari.com",
      websiteUrl: "https://www.ferrari.com",
      category: "BRAND",
      industry: "Automotive",
      opportunityScore: 88,
      compatibilityScore: 84,
      estimatedValueEur: 12000,
      summary: "Dati verificati dal sito ufficiale.",
      socialLinks: ["https://www.instagram.com/ferrari"],
      dataSourceUrl: "https://www.ferrari.com",
      verified: true,
      status: "QUALIFIED",
      createdAt: now,
      updatedAt: now,
    })
  );

  await assertSucceeds(
    aliceDb.collection(`users/${ALICE_UID}/markContacts`).doc("cnt1").set({
      userId: ALICE_UID,
      leadId: "lead1",
      companyName: "Ferrari S.p.A.",
      fullName: "Ufficio Stampa & Partnership",
      roleTitle: "Brand Partnerships",
      email: "press@ferrari.com",
      sourceUrl: "https://www.ferrari.com",
      classification: "HOT",
      gdprBasis: "PUBLIC_PRESS_CONTACT",
      verified: true,
      createdAt: now,
      updatedAt: now,
    })
  );

  await assertSucceeds(
    aliceDb.collection(`users/${ALICE_UID}/markDeals`).doc("deal1").set({
      userId: ALICE_UID,
      leadId: "lead1",
      companyName: "Ferrari S.p.A.",
      title: "Sponsorizzazione Tech & Luxury Q1",
      stage: "AWAITING_APPROVAL",
      estimatedValueEur: 12000,
      realizedValueEur: 0,
      sponsorTier: "Gold Partner",
      proposalSummary: "Pacchetto visibilità integrato.",
      emailSubject: "Proposta di collaborazione",
      emailDraft: "Gentile team...",
      pricingStrategy: "Pacchetto trimestrale modulare",
      humanApproved: false,
      nextFollowUpEpochMs: 1797000000000,
      createdAt: now,
      updatedAt: now,
    })
  );

  await assertSucceeds(
    aliceDb.collection(`users/${ALICE_UID}/markDeals`).doc("deal1").update({
      humanApproved: true,
      stage: "SENT",
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  await assertSucceeds(
    aliceDb.collection(`users/${ALICE_UID}/markCampaigns`).doc("camp1").set({
      userId: ALICE_UID,
      dealId: "deal1",
      companyName: "Ferrari S.p.A.",
      recipientEmail: "press@ferrari.com",
      channel: "EMAIL_INTENT",
      status: "AWAITING_APPROVAL",
      gdprCompliant: true,
      humanApproved: false,
      sentCount: 0,
      replyCount: 0,
      followUpDays: 5,
      notes: "Richiede conferma utente",
      createdAt: now,
      updatedAt: now,
    })
  );

  await assertSucceeds(
    aliceDb.collection(`users/${ALICE_UID}/markLogs`).doc("log1").set({
      userId: ALICE_UID,
      agentRole: "RESEARCH_AGENT",
      actionTitle: "Analisi dominio ferrari.com",
      outcomeSummary: "Estratti metadati pubblici e contatti verificati.",
      targetCompany: "Ferrari S.p.A.",
      estimatedTokens: 640,
      status: "SUCCESS",
      createdAtEpochMs: Date.now() - 1000,
      createdAt: now,
    })
  );

  await assertSucceeds(
    aliceDb.collection(`users/${ALICE_UID}/markInsights`).doc("ins1").set({
      userId: ALICE_UID,
      title: "Tasso risposta sponsor tech",
      metricBasis: "Basato su 1 trattativa analizzata",
      recommendation: "Privilegiare contatti stampa ufficiali con punteggio > 75.",
      conversionRatePercent: 40,
      createdAt: now,
    })
  );

  // Reject out-of-range opportunityScore (>100)
  await assertFails(
    aliceDb.collection(`users/${ALICE_UID}/markLeads`).doc("lead_bad").set({
      userId: ALICE_UID,
      companyName: "Bad Score",
      domain: "bad.com",
      websiteUrl: "https://bad.com",
      category: "BRAND",
      industry: "Tech",
      opportunityScore: 150,
      compatibilityScore: 50,
      estimatedValueEur: 1000,
      summary: "Invalid",
      socialLinks: [],
      dataSourceUrl: "https://bad.com",
      verified: false,
      status: "DISCOVERED",
      createdAt: now,
      updatedAt: now,
    })
  );

  // Reject cross-user read on Bob reading Alice's MARK CRM
  await assertFails(bobDb.collection(`users/${ALICE_UID}/markLeads`).get());
  await assertFails(bobDb.collection(`users/${ALICE_UID}/markDeals`).get());
});

