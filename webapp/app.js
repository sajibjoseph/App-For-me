import { initializeApp } from "https://www.gstatic.com/firebasejs/11.10.0/firebase-app.js";
import {
  getAuth,
  onAuthStateChanged,
  signInWithEmailAndPassword,
  createUserWithEmailAndPassword,
  sendPasswordResetEmail,
  updateProfile,
  GoogleAuthProvider,
  signInWithPopup,
  signOut
} from "https://www.gstatic.com/firebasejs/11.10.0/firebase-auth.js";
import {
  getFirestore,
  doc,
  getDoc,
  setDoc,
  updateDoc,
  deleteDoc,
  addDoc,
  collection,
  query,
  where,
  onSnapshot,
  writeBatch,
  deleteField,
  arrayUnion,
  arrayRemove,
  serverTimestamp
} from "https://www.gstatic.com/firebasejs/11.10.0/firebase-firestore.js";
import {
  getAI,
  GoogleAIBackend,
  getGenerativeModel,
  Schema
} from "https://www.gstatic.com/firebasejs/11.10.0/firebase-ai.js";
import { DEFAULT_FIREBASE_CONFIG } from "./firebase-config.js";
import { renderQrToCanvas } from "./qr.js";

const THEME_KEY = "roomledger_theme_mode";
const ROOMMATE_SESSION_KEY = "roomledger_roommate_session";
const WEB_CONFIG_OVERRIDE_KEY = "roomledger_firebase_web_config";
const CANONICAL_WEB_APP_URL = "https://room-ledger-marfa.web.app";
const WEB_APP_VERSION_CODE = 3;
const WEB_APP_VERSION_NAME = "3.0";

const CATEGORIES = [
  { id: "HOUSE_RENT", label: "House Rent", shortLabel: "Rent", pillClass: "cat-rent" },
  { id: "ELECTRICITY", label: "Electricity & Utilities", shortLabel: "Electricity", pillClass: "cat-elec" },
  { id: "INTERNET", label: "Internet", shortLabel: "Internet", pillClass: "cat-net" },
  { id: "FOOD_GROCERIES", label: "Food & Groceries", shortLabel: "Food", pillClass: "cat-food" },
  { id: "OTHER", label: "Household & Other", shortLabel: "Other", pillClass: "cat-other" }
];

const state = {
  theme: localStorage.getItem(THEME_KEY) || "dark",
  authView: "main", // "main" | "email"
  emailMode: "signin", // "signin" | "signup"
  onboardingMode: readCodeFromUrl() ? "join" : "join", // "join" | "create"
  authError: null,
  authInfo: null,
  authBusy: false,
  firebaseReady: false,
  firebaseUser: null,
  roommateSession: null,
  userProfile: null,
  household: null,
  expenses: [],
  settlements: [],
  recurringBills: [],
  paymentNudges: [],
  liveExpenseAlerts: [],
  appUpdateConfig: null,
  dismissedUpdateCode: null,
  forceShowUpdatePopup: false,
  selectedMonthKey: currentMonthKey(),
  activeTab: "sheet", // "sheet" | "history" | "bills" | "room"
  historySearch: "",
  historyCategory: "ALL",
  modal: null, // null | "add_expense" | "settle" | "receipt" | "expense_detail" | "confirm"
  settleTarget: null,
  receiptModal: null,
  expenseDetail: null,
  confirmDialog: null,
  prefillCode: readCodeFromUrl()
};

let firebaseApp = null;
let receiptAiModel = null;
let auth = null;
let db = null;
let unsubscribers = [];
let subUnsubscribers = [];
let activeCameraStream = null;
const notifiedExpenseIds = new Set();
const notifiedWebNudgeIds = new Set();
const locallyCreatedExpenseIds = new Set();

function stopActiveCamera() {
  if (activeCameraStream) {
    for (const track of activeCameraStream.getTracks()) {
      try { track.stop(); } catch { /* ignore */ }
    }
    activeCameraStream = null;
  }
}

function applyTheme(mode) {
  state.theme = mode === "dark" ? "dark" : "light";
  localStorage.setItem(THEME_KEY, state.theme);
  document.documentElement.setAttribute("data-theme", state.theme);
}

function loadRoommateSession() {
  try {
    const raw = localStorage.getItem(ROOMMATE_SESSION_KEY);
    if (!raw) return null;
    const parsed = JSON.parse(raw);
    if (parsed && parsed.householdId && parsed.homeownerCode && parsed.memberId) {
      return parsed;
    }
  } catch {
    // ignore corrupt session
  }
  return null;
}

function saveRoommateSession(session) {
  state.roommateSession = session;
  if (session) {
    localStorage.setItem(ROOMMATE_SESSION_KEY, JSON.stringify(session));
  } else {
    localStorage.removeItem(ROOMMATE_SESSION_KEY);
  }
}

function readCodeFromUrl() {
  try {
    const params = new URLSearchParams(window.location.search);
    const code = (params.get("code") || "").toUpperCase().replace(/[^A-Z0-9]/g, "").slice(0, 10);
    return code;
  } catch {
    return "";
  }
}

function loadEffectiveFirebaseConfig() {
  try {
    const raw = localStorage.getItem(WEB_CONFIG_OVERRIDE_KEY);
    if (raw) {
      const override = JSON.parse(raw);
      return { ...DEFAULT_FIREBASE_CONFIG, ...override };
    }
  } catch {
    // ignore
  }
  return { ...DEFAULT_FIREBASE_CONFIG };
}

function isConfigPlaceholder(cfg) {
  return !cfg.apiKey || cfg.apiKey.startsWith("YOUR_") || !cfg.appId || cfg.appId.startsWith("YOUR_");
}

function showToast(msg) {
  const el = document.getElementById("toast");
  if (!el) return;
  el.textContent = msg;
  el.classList.remove("hidden");
  clearTimeout(showToast._timer);
  showToast._timer = setTimeout(() => el.classList.add("hidden"), 2800);
}

function currentMonthKey() {
  const d = new Date();
  return `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, "0")}`;
}

function formatMonthLabel(monthKey) {
  const [y, m] = (monthKey || "").split("-").map(Number);
  if (!y || !m) return monthKey;
  return new Date(y, m - 1, 1).toLocaleDateString("en-US", { month: "short", year: "numeric" });
}

function formatMoney(cents, sym = "$") {
  const neg = cents < 0;
  const val = (Math.abs(cents) / 100).toLocaleString("en-US", {
    minimumFractionDigits: 2,
    maximumFractionDigits: 2
  });
  return `${neg ? "-" : ""}${sym}${val}`;
}

function parseAmountToCents(raw) {
  const cleaned = String(raw || "").replace(/[$,\s]/g, "");
  if (!cleaned) return null;
  const terms = cleaned.split("+").filter(Boolean);
  if (!terms.length) return null;
  let sum = 0;
  for (const t of terms) {
    const n = Number(t);
    if (!Number.isFinite(n) || n < 0) return null;
    sum += n;
  }
  const cents = Math.round(sum * 100);
  return cents > 0 && cents <= 100000000 ? cents : null;
}

function computeEqualSplits(totalCents, memberIds) {
  const result = {};
  if (!memberIds.length || totalCents <= 0) return result;
  const base = Math.floor(totalCents / memberIds.length);
  let rem = totalCents % memberIds.length;
  for (const id of memberIds) {
    result[id] = base + (rem > 0 ? 1 : 0);
    if (rem > 0) rem -= 1;
  }
  return result;
}

function generateHomeownerCode() {
  const chars = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
  const bytes = new Uint8Array(8);
  crypto.getRandomValues(bytes);
  return Array.from(bytes, (b) => chars[b % chars.length]).join("");
}

function memberList(hh) {
  if (!hh || !hh.members) return [];
  return Object.entries(hh.members)
    .map(([memberId, p]) => ({
      memberId,
      name: p.name || "Roommate",
      openingBalanceCents: Number(p.openingBalanceCents || 0),
      linkedUid: p.linkedUid || ""
    }))
    .sort((a, b) => a.name.toLowerCase().localeCompare(b.name.toLowerCase()));
}

function memberName(hh, id) {
  return hh?.members?.[id]?.name || "Roommate";
}

function effectiveFixedRentCents(hh, bills) {
  const rentBill = bills.find((b) => b.id === "fixed_house_rent" || b.category === "HOUSE_RENT");
  if (rentBill && Number(rentBill.amountCents) > 0) return Number(rentBill.amountCents);
  if (hh && Number(hh.fixedRentCents) > 0) return Number(hh.fixedRentCents);
  return 93500;
}

function computeAvailableMonthKeys() {
  const set = new Set([currentMonthKey()]);
  for (const e of state.expenses) if (e.monthKey) set.add(e.monthKey);
  for (const s of state.settlements) if (s.monthKey) set.add(s.monthKey);
  return Array.from(set).sort();
}

function calculateMonthlySheet() {
  const hh = state.household;
  const monthKey = state.selectedMonthKey;
  const members = memberList(hh);
  const monthExpenses = state.expenses
    .filter((e) => e.monthKey === monthKey)
    .sort((a, b) => (b.createdAt?.seconds || 0) - (a.createdAt?.seconds || 0));
  const monthSettlements = state.settlements
    .filter((s) => s.monthKey === monthKey)
    .sort((a, b) => (b.createdAt?.seconds || 0) - (a.createdAt?.seconds || 0));
  const priorExpenses = state.expenses.filter((e) => e.monthKey && e.monthKey < monthKey);
  const priorSettlements = state.settlements.filter((s) => s.monthKey && s.monthKey < monthKey);

  const totalCents = monthExpenses.reduce((acc, e) => acc + Number(e.totalCents || 0), 0);
  const perPersonCents = members.length ? Math.round(totalCents / members.length) : 0;

  const memberRows = members.map((m) => {
    const id = m.memberId;
    const priorSpent = priorExpenses.filter((e) => e.paidByMemberId === id).reduce((a, e) => a + Number(e.totalCents || 0), 0);
    const priorShare = priorExpenses.reduce((a, e) => a + Number(e.splits?.[id] || 0), 0);
    const priorOut = priorSettlements.filter((s) => s.fromMemberId === id).reduce((a, s) => a + Number(s.amountCents || 0), 0);
    const priorIn = priorSettlements.filter((s) => s.toMemberId === id).reduce((a, s) => a + Number(s.amountCents || 0), 0);
    const lastMonthBalanceCents = m.openingBalanceCents + priorShare - priorSpent - priorOut + priorIn;

    const spentCents = monthExpenses.filter((e) => e.paidByMemberId === id).reduce((a, e) => a + Number(e.totalCents || 0), 0);
    const shareCents = monthExpenses.reduce((a, e) => a + Number(e.splits?.[id] || 0), 0);
    const settledOut = monthSettlements.filter((s) => s.fromMemberId === id).reduce((a, s) => a + Number(s.amountCents || 0), 0);
    const settledIn = monthSettlements.filter((s) => s.toMemberId === id).reduce((a, s) => a + Number(s.amountCents || 0), 0);

    const thisMonthPendingCents = lastMonthBalanceCents + shareCents - spentCents - settledOut + settledIn;
    return {
      ...m,
      spentCents,
      shareCents,
      lastMonthBalanceCents,
      thisMonthPendingCents
    };
  });

  // Minimum cash-flow greedy simplification (matches Android MonthlyLedgerCalculator)
  const debtors = memberRows
    .filter((r) => r.thisMonthPendingCents > 0)
    .map((r) => ({ row: r, rem: r.thisMonthPendingCents }))
    .sort((a, b) => b.rem - a.rem);
  const creditors = memberRows
    .filter((r) => r.thisMonthPendingCents < 0)
    .map((r) => ({ row: r, rem: -r.thisMonthPendingCents }))
    .sort((a, b) => b.rem - a.rem);

  const transfers = [];
  let i = 0;
  let j = 0;
  while (i < debtors.length && j < creditors.length) {
    const amt = Math.min(debtors[i].rem, creditors[j].rem);
    if (amt > 0) {
      transfers.push({
        fromMemberId: debtors[i].row.memberId,
        fromName: debtors[i].row.name,
        toMemberId: creditors[j].row.memberId,
        toName: creditors[j].row.name,
        amountCents: amt
      });
    }
    debtors[i].rem -= amt;
    creditors[j].rem -= amt;
    if (debtors[i].rem === 0) i++;
    if (creditors[j].rem === 0) j++;
  }

  return {
    monthKey,
    monthLabel: formatMonthLabel(monthKey),
    totalCents,
    perPersonCents,
    memberRows,
    transfers,
    monthExpenses,
    monthSettlements,
    totalLastMonthCents: memberRows.reduce((a, r) => a + r.lastMonthBalanceCents, 0),
    totalPendingCents: memberRows.reduce((a, r) => a + r.thisMonthPendingCents, 0)
  };
}

function clearSubListeners() {
  for (const unsub of subUnsubscribers) {
    try { unsub(); } catch { /* ignore */ }
  }
  subUnsubscribers = [];
}

function clearSubscriptions() {
  clearSubListeners();
  for (const unsub of unsubscribers) {
    try {
      unsub();
    } catch {
      // ignore
    }
  }
  unsubscribers = [];
}

function getBrowserNotificationPermission() {
  if (typeof window === "undefined" || !("Notification" in window)) return "unsupported";
  return window.Notification.permission;
}

async function requestBrowserNotificationPermission() {
  if (typeof window === "undefined" || !("Notification" in window)) {
    showToast("Browser notifications are not supported on this device.");
    return "unsupported";
  }
  try {
    const result = await window.Notification.requestPermission();
    if (result === "granted") {
      showToast("Firebase expense notifications enabled!");
    } else if (result === "denied") {
      showToast("Browser notifications are blocked in site settings.");
    }
    render();
    return result;
  } catch {
    return window.Notification.permission;
  }
}

function dismissLiveExpenseAlert(alertId) {
  state.liveExpenseAlerts = state.liveExpenseAlerts.filter((a) => a.id !== alertId);
  render();
}

function triggerIncomingExpenseNotification({ id, payerName, title, totalFormatted }) {
  const safePayer = (payerName || "Roommate").trim();
  const safeTitle = (title || "Expense").trim();
  const safeTotal = (totalFormatted || "$0.00").trim();

  // 1. Push to in-app live Firebase popup banner stack (Payer name, expense title, and total amount only)
  state.liveExpenseAlerts = [
    {
      id,
      payerName: safePayer,
      title: safeTitle,
      totalFormatted: safeTotal
    },
    ...state.liveExpenseAlerts.filter((a) => a.id !== id)
  ].slice(0, 4);

  showToast(`${safePayer} added ${safeTitle} · ${safeTotal}`);

  // 2. Fire native Browser / OS Notification if permitted and user has notifications enabled
  const userNotifsEnabled = state.userProfile?.notificationsEnabled !== false;
  if (userNotifsEnabled && getBrowserNotificationPermission() === "granted") {
    try {
      const notif = new window.Notification(`${safePayer} added ${safeTitle}`, {
        body: `Total: ${safeTotal}`,
        tag: `roomledger-expense-${id}`
      });
      notif.onclick = () => {
        try { window.focus(); } catch { /* ignore */ }
        notif.close();
      };
    } catch {
      // Ignore environments where Notification constructor is restricted
    }
  }
}

function appendExpenseNudgesToBatch(
  batch,
  hh,
  actorId,
  expenseId,
  paidByMemberId,
  expenseTitle,
  totalCents,
  excludeCreatorUid = actorId
) {
  if (!hh || !hh.id || !hh.members || !actorId) return 0;
  const sym = hh.currencySymbol || "$";
  const payerName = memberName(hh, paidByMemberId);
  const cleanTitle = String(expenseTitle || "Expense").trim().slice(0, 90) || "Expense";
  const formattedTotal = formatMoney(totalCents, sym);
  // Message strictly includes Payer name, expense title, and total amount only
  const message = `${payerName} added ${cleanTitle} (${formattedTotal})`.slice(0, 240);
  const safeAmountCents = Math.max(1, Math.min(100000000, Math.round(Number(totalCents) || 1)));
  const memberUids = Array.isArray(hh.memberUids) ? hh.memberUids : [actorId];

  // Auto-acknowledge older expense nudges sent by this actor so only the newest alert banner stays active
  for (const oldNudge of state.paymentNudges) {
    if (
      !oldNudge.acknowledged &&
      oldNudge.createdByUid === actorId &&
      String(oldNudge.id || "").startsWith("exp_nudge_")
    ) {
      batch.update(doc(db, "households", hh.id, "paymentNudges", oldNudge.id), {
        acknowledged: true
      });
    }
  }

  let writtenCount = 0;
  for (const [targetMemberId, memberProfile] of Object.entries(hh.members)) {
    const targetUid = String(memberProfile?.linkedUid || targetMemberId).slice(0, 128);
    // Do not send a notification to the user who logged or relayed the expense
    if (
      targetMemberId === actorId ||
      targetUid === actorId ||
      targetMemberId === excludeCreatorUid ||
      targetUid === excludeCreatorUid
    ) {
      continue;
    }

    // Firestore rule requires fromMemberId != toMemberId
    const fromMemberId = paidByMemberId && paidByMemberId !== targetMemberId ? paidByMemberId : (excludeCreatorUid || actorId);
    if (!fromMemberId || fromMemberId === targetMemberId) continue;

    const rawNudgeId = `exp_nudge_${expenseId}_${targetMemberId}`.replace(/[^a-zA-Z0-9_-]/g, "_").slice(0, 120);
    if (state.paymentNudges.some((n) => n.id === rawNudgeId)) continue;

    const nudgeRef = doc(db, "households", hh.id, "paymentNudges", rawNudgeId);
    batch.set(nudgeRef, {
      fromMemberId: String(fromMemberId).slice(0, 128),
      toMemberId: String(targetMemberId).slice(0, 128),
      toUid: targetUid,
      amountCents: safeAmountCents,
      message,
      acknowledged: false,
      accessCode: hh.inviteCode,
      memberUids,
      createdByUid: actorId,
      createdAt: serverTimestamp()
    });
    writtenCount++;
  }
  return writtenCount;
}

async function acknowledgeNudgeWeb(nudgeId) {
  const hh = state.household;
  if (!hh || !nudgeId) return;
  try {
    await updateDoc(doc(db, "households", hh.id, "paymentNudges", nudgeId), {
      acknowledged: true
    });
  } catch (err) {
    console.warn("Could not acknowledge nudge:", err.message);
  }
}

function subscribeHouseholdData(householdId, uid) {
  clearSubListeners();
  let subAttachedForHousehold = null;
  let expensesBaselineLoaded = false;
  let nudgesBaselineLoaded = false;

  const hhRef = doc(db, "households", householdId);
  const hhUnsub = onSnapshot(
    hhRef,
    (snap) => {
      if (!snap.exists()) {
        clearSubListeners();
        subAttachedForHousehold = null;
        state.household = null;
        state.expenses = [];
        state.settlements = [];
        state.recurringBills = [];
        state.paymentNudges = [];
        state.liveExpenseAlerts = [];
        updateDoc(doc(db, "users", uid), { householdId: null, updatedAt: serverTimestamp() }).catch(() => {});
        showToast("This household was deleted or is no longer available.");
        render();
        return;
      }
      const hh = { id: snap.id, ...snap.data() };
      const memberUids = Array.isArray(hh.memberUids) ? hh.memberUids : [];
      if (!memberUids.includes(uid)) {
        clearSubListeners();
        subAttachedForHousehold = null;
        state.household = null;
        state.expenses = [];
        state.settlements = [];
        state.recurringBills = [];
        state.paymentNudges = [];
        state.liveExpenseAlerts = [];
        updateDoc(doc(db, "users", uid), { householdId: null, updatedAt: serverTimestamp() }).catch(() => {});
        showToast(`You are no longer a member of ${hh.name}.`);
        render();
        return;
      }
      state.household = hh;

      if (subAttachedForHousehold !== householdId) {
        clearSubListeners();
        subAttachedForHousehold = householdId;
        expensesBaselineLoaded = false;
        nudgesBaselineLoaded = false;

        const watchSub = (subName, setter, onDocsSnapshot) => {
          const colRef = collection(db, "households", householdId, subName);
          subUnsubscribers.push(
            onSnapshot(
              colRef,
              (subSnap) => {
                const list = subSnap.docs.map((d) => ({ id: d.id, ...d.data() }));
                setter(list);
                if (onDocsSnapshot) {
                  onDocsSnapshot(list, subSnap);
                }
                const avail = computeAvailableMonthKeys();
                if (!avail.includes(state.selectedMonthKey)) {
                  state.selectedMonthKey = avail[avail.length - 1] || currentMonthKey();
                }
                render();
              },
              (err) => {
                console.warn(`Sync warning on ${subName}:`, err.code);
              }
            )
          );
        };

        watchSub(
          "expenses",
          (list) => { state.expenses = list; },
          (list) => {
            if (!expensesBaselineLoaded) {
              for (const exp of list) {
                notifiedExpenseIds.add(exp.id);
              }
              expensesBaselineLoaded = true;
              return;
            }
            const curHh = state.household;
            const sym = curHh?.currencySymbol || "$";
            for (const exp of list) {
              if (!notifiedExpenseIds.has(exp.id)) {
                notifiedExpenseIds.add(exp.id);
                const payerName = memberName(curHh, exp.paidByMemberId);
                const cleanTitle = exp.title || "Expense";
                const totalFormatted = formatMoney(exp.totalCents || 0, sym);
                if (!locallyCreatedExpenseIds.has(exp.id)) {
                  triggerIncomingExpenseNotification({
                    id: exp.id,
                    payerName,
                    title: cleanTitle,
                    totalFormatted
                  });
                }
                // Bridge expenses added from an already-installed Android APK into paymentNudges for other roommates' Android phones
                const prefix = `exp_nudge_${exp.id}_`.replace(/[^a-zA-Z0-9_-]/g, "_");
                const alreadyBridged = state.paymentNudges.some((n) => String(n.id || "").startsWith(prefix));
                if (!alreadyBridged && curHh) {
                  try {
                    const relayBatch = writeBatch(db);
                    const count = appendExpenseNudgesToBatch(
                      relayBatch,
                      curHh,
                      uid,
                      exp.id,
                      exp.paidByMemberId,
                      cleanTitle,
                      exp.totalCents || 0,
                      exp.createdByUid || uid
                    );
                    if (count > 0) {
                      relayBatch.commit().catch(() => {});
                    }
                  } catch {
                    // ignore relay race condition
                  }
                }
              }
            }
          }
        );
        watchSub("settlements", (list) => { state.settlements = list; });
        watchSub("recurringBills", (list) => { state.recurringBills = list; });
        watchSub(
          "paymentNudges",
          (list) => { state.paymentNudges = list; },
          (list) => {
            if (!nudgesBaselineLoaded) {
              for (const n of list) {
                notifiedWebNudgeIds.add(n.id);
              }
              nudgesBaselineLoaded = true;
              return;
            }
            const curHh = state.household;
            const sym = curHh?.currencySymbol || "$";
            for (const n of list) {
              if (!n.acknowledged && !notifiedWebNudgeIds.has(n.id)) {
                notifiedWebNudgeIds.add(n.id);
                const isForMe = n.toUid === uid || n.toMemberId === uid;
                if (isForMe && n.createdByUid !== uid && !String(n.id || "").startsWith("exp_nudge_")) {
                  const sender = memberName(curHh, n.fromMemberId);
                  const amt = formatMoney(n.amountCents || 0, sym);
                  triggerIncomingExpenseNotification({
                    id: n.id,
                    payerName: sender,
                    title: n.message || "Payment Reminder",
                    totalFormatted: amt
                  });
                }
              }
            }
          }
        );
        // Watch household-scoped App Update popup config
        const updateDocRef = doc(db, "households", householdId, "appUpdates", "latest");
        subUnsubscribers.push(
          onSnapshot(
            updateDocRef,
            (updSnap) => {
              state.appUpdateConfig = updSnap.exists() ? { id: updSnap.id, ...updSnap.data() } : null;
              render();
            },
            () => {
              state.appUpdateConfig = null;
            }
          )
        );
      }
      render();
    },
    (err) => {
      showToast(err.message || "Could not sync household.");
    }
  );
  unsubscribers.push(hhUnsub);
}

async function ensureHomeownerProfileAndWatch(user) {
  clearSubscriptions();
  const userRef = doc(db, "users", user.uid);
  const existing = await getDoc(userRef);
  const safeName = (user.displayName || user.email?.split("@")[0] || "Member").trim().slice(0, 80) || "Member";
  const safeEmail = (user.email || "").trim().slice(0, 160);

  if (!existing.exists()) {
    await setDoc(userRef, {
      userId: user.uid,
      displayName: safeName,
      email: safeEmail,
      notificationsEnabled: true,
      createdAt: serverTimestamp(),
      updatedAt: serverTimestamp()
    });
  }

  let watchedHouseholdId = null;
  unsubscribers.push(
    onSnapshot(userRef, (snap) => {
      state.userProfile = snap.exists() ? snap.data() : null;
      const hhId = state.userProfile?.householdId || null;
      if (hhId && watchedHouseholdId !== hhId) {
        watchedHouseholdId = hhId;
        subscribeHouseholdData(hhId, user.uid);
      } else if (!hhId) {
        watchedHouseholdId = null;
        clearSubListeners();
        state.household = null;
        state.expenses = [];
        state.settlements = [];
        state.recurringBills = [];
        render();
      }
    })
  );
}

async function joinHouseholdAuthenticatedWeb(rawCode, rawDisplayName) {
  const user = state.firebaseUser;
  if (!user) throw new Error("Please sign in with Google (Gmail) or Email first.");

  const code = rawCode.trim().toUpperCase().replace(/[^A-Z0-9]/g, "");
  const displayName = (rawDisplayName || user.displayName || user.email?.split("@")[0] || "Roommate").trim().slice(0, 60) || "Roommate";
  if (!/^[A-Z0-9]{6,10}$/.test(code)) {
    throw new Error("Enter a valid Homeowner Code (6–10 letters/numbers).");
  }

  const codeSnap = await getDoc(doc(db, "inviteCodes", code));
  if (!codeSnap.exists()) {
    throw new Error(`Homeowner code "${code}" was not found.`);
  }
  const householdId = codeSnap.data().householdId;
  const hhRef = doc(db, "households", householdId);
  const hhSnap = await getDoc(hhRef);
  if (!hhSnap.exists()) {
    throw new Error("Household no longer exists.");
  }
  const hh = hhSnap.data();
  const existingUids = Array.isArray(hh.memberUids) ? hh.memberUids : [];
  const existingMembersCount = Object.keys(hh.members || {}).length;

  if (!existingUids.includes(user.uid)) {
    if (existingUids.length >= 12 || existingMembersCount >= 16) {
      throw new Error("This household has reached its roommate limit.");
    }
    const palette = ["#0284C7", "#7C3AED", "#D97706", "#0D9488", "#DC2626", "#059669"];
    const color = palette[existingMembersCount % palette.length];
    await updateDoc(hhRef, {
      memberUids: arrayUnion(user.uid),
      [`members.${user.uid}`]: {
        name: displayName,
        avatarColorHex: color,
        openingBalanceCents: 0,
        linkedUid: user.uid
      },
      updatedAt: serverTimestamp()
    });
  }

  await updateDoc(doc(db, "users", user.uid), {
    householdId,
    updatedAt: serverTimestamp()
  });
  state.prefillCode = "";
  showToast(`Joined ${hh.name} securely!`);
}

async function createHouseholdWeb(roomName, roommatesCsv, currencySymbol) {
  const user = state.firebaseUser;
  if (!user) throw new Error("Please sign in first.");
  const cleanName = roomName.trim().slice(0, 60) || "Our Home";
  const cleanCurrency = (currencySymbol || "$").trim().slice(0, 4) || "$";
  const code = generateHomeownerCode();
  const hhRef = doc(collection(db, "households"));
  const creatorName = (user.displayName || user.email?.split("@")[0] || "Homeowner").trim().slice(0, 60) || "Homeowner";

  const members = {
    [user.uid]: {
      name: creatorName,
      avatarColorHex: "#111318",
      openingBalanceCents: 0,
      linkedUid: user.uid
    }
  };
  roommatesCsv
    .split(",")
    .map((s) => s.trim().slice(0, 60))
    .filter(Boolean)
    .slice(0, 10)
    .forEach((rm, idx) => {
      const slotId = `rm_${idx + 1}_${crypto.randomUUID().replace(/-/g, "").slice(0, 6)}`;
      members[slotId] = {
        name: rm,
        avatarColorHex: "#374151",
        openingBalanceCents: 0,
        linkedUid: ""
      };
    });

  const batch = writeBatch(db);
  batch.set(hhRef, {
    name: cleanName,
    inviteCode: code,
    currencySymbol: cleanCurrency,
    memberUids: [user.uid],
    members,
    rentIncludesElectricity: true,
    fixedRentCents: 93500,
    allowRoommatesRentSplit: true,
    createdByUid: user.uid,
    createdAt: serverTimestamp(),
    updatedAt: serverTimestamp()
  });
  batch.set(doc(db, "inviteCodes", code), {
    code,
    householdId: hhRef.id,
    householdName: cleanName,
    createdByUid: user.uid,
    createdAt: serverTimestamp()
  });
  batch.update(doc(db, "users", user.uid), {
    householdId: hhRef.id,
    updatedAt: serverTimestamp()
  });
  await batch.commit();

  const ids = Object.keys(members);
  const billsBatch = writeBatch(db);
  billsBatch.set(doc(db, "households", hhRef.id, "recurringBills", "fixed_house_rent"), {
    title: "House Rent",
    category: "HOUSE_RENT",
    amountCents: 93500,
    frequency: "MONTHLY",
    dueDayOfMonth: 1,
    paidByMemberId: user.uid,
    splitType: "EQUAL",
    splits: computeEqualSplits(93500, ids),
    autoPost: true,
    active: true,
    accessCode: code,
    memberUids: [user.uid],
    createdByUid: user.uid,
    createdAt: serverTimestamp(),
    updatedAt: serverTimestamp()
  });
  billsBatch.set(doc(db, "households", hhRef.id, "recurringBills", "fixed_internet"), {
    title: "Internet",
    category: "INTERNET",
    amountCents: 4021,
    frequency: "MONTHLY",
    dueDayOfMonth: 1,
    paidByMemberId: user.uid,
    splitType: "EQUAL",
    splits: computeEqualSplits(4021, ids),
    autoPost: true,
    active: true,
    accessCode: code,
    memberUids: [user.uid],
    createdByUid: user.uid,
    createdAt: serverTimestamp(),
    updatedAt: serverTimestamp()
  });
  await billsBatch.commit();
  showToast(`Household created! Code: ${code}`);
}

function activeActorId() {
  return state.firebaseUser ? state.firebaseUser.uid : "";
}

function isHouseOwnerSession() {
  return Boolean(state.firebaseUser && state.household && state.firebaseUser.uid === state.household.createdByUid);
}

function getAuthProviderInfo(user) {
  const ids = (user?.providerData || []).map((p) => p.providerId);
  const hasGoogle = ids.includes("google.com");
  const hasPassword = ids.includes("password");
  const label = hasGoogle && hasPassword
    ? "Google (Gmail) & Email"
    : hasGoogle
      ? "Google (Gmail)"
      : hasPassword
        ? "Email & Password"
        : "Verified Account";
  return { label, hasGoogle, hasPassword };
}

const MAX_RECEIPT_BASE64_CHARS = 520000;

function encodeCanvasToBoundedJpegBase64(canvas, maxChars = MAX_RECEIPT_BASE64_CHARS, preferredQualities = [0.76, 0.62, 0.48, 0.36]) {
  for (const q of preferredQualities) {
    const dataUrl = canvas.toDataURL("image/jpeg", q);
    const b64 = dataUrl.split(",")[1] || "";
    if (b64.length > 0 && b64.length <= maxChars) {
      return b64;
    }
  }
  const small = document.createElement("canvas");
  small.width = Math.max(1, Math.round(canvas.width * 0.65));
  small.height = Math.max(1, Math.round(canvas.height * 0.65));
  const ctx = small.getContext("2d");
  ctx.drawImage(canvas, 0, 0, small.width, small.height);
  const b64 = (small.toDataURL("image/jpeg", 0.42).split(",")[1] || "");
  if (!b64 || b64.length > maxChars) {
    throw new Error("Photo is too large to upload. Try a closer crop.");
  }
  return b64;
}

async function compressImageFileToJpegBase64(file, maxDim = 960) {
  if (!file || !file.type || !file.type.startsWith("image/")) {
    throw new Error("Please select a valid image file.");
  }
  if (file.size > 20 * 1024 * 1024) {
    throw new Error("Image file is too large (max 20 MB).");
  }
  const objectUrl = URL.createObjectURL(file);
  try {
    const img = await new Promise((resolve, reject) => {
      const i = new Image();
      i.onload = () => resolve(i);
      i.onerror = () => reject(new Error("Could not read image photo."));
      i.src = objectUrl;
    });
    const scale = Math.min(1, maxDim / Math.max(img.naturalWidth || 1, img.naturalHeight || 1));
    const canvas = document.createElement("canvas");
    canvas.width = Math.max(1, Math.round((img.naturalWidth || 1) * scale));
    canvas.height = Math.max(1, Math.round((img.naturalHeight || 1) * scale));
    const ctx = canvas.getContext("2d");
    ctx.drawImage(img, 0, 0, canvas.width, canvas.height);
    const archiveB64 = encodeCanvasToBoundedJpegBase64(canvas);

    // Build an ultra-compact ~40-65KB 640px JPEG specifically for instant OCR
    const ocrScale = Math.min(1, 640 / Math.max(canvas.width, canvas.height));
    const ocrCanvas = document.createElement("canvas");
    ocrCanvas.width = Math.max(1, Math.round(canvas.width * ocrScale));
    ocrCanvas.height = Math.max(1, Math.round(canvas.height * ocrScale));
    ocrCanvas.getContext("2d").drawImage(canvas, 0, 0, ocrCanvas.width, ocrCanvas.height);
    const ocrB64 = encodeCanvasToBoundedJpegBase64(ocrCanvas, 120000, [0.68, 0.54, 0.42]);
    return { archiveB64, ocrB64 };
  } finally {
    URL.revokeObjectURL(objectUrl);
  }
}

function captureVideoFrameToJpegBase64(videoEl) {
  const vw = videoEl.videoWidth || 1280;
  const vh = videoEl.videoHeight || 720;
  const scale = Math.min(1, 960 / Math.max(vw, vh));
  const canvas = document.createElement("canvas");
  canvas.width = Math.max(1, Math.round(vw * scale));
  canvas.height = Math.max(1, Math.round(vh * scale));
  const ctx = canvas.getContext("2d");
  ctx.drawImage(videoEl, 0, 0, canvas.width, canvas.height);
  const archiveB64 = encodeCanvasToBoundedJpegBase64(canvas);

  const ocrScale = Math.min(1, 640 / Math.max(canvas.width, canvas.height));
  const ocrCanvas = document.createElement("canvas");
  ocrCanvas.width = Math.max(1, Math.round(canvas.width * ocrScale));
  ocrCanvas.height = Math.max(1, Math.round(canvas.height * ocrScale));
  ocrCanvas.getContext("2d").drawImage(canvas, 0, 0, ocrCanvas.width, ocrCanvas.height);
  const ocrB64 = encodeCanvasToBoundedJpegBase64(ocrCanvas, 120000, [0.68, 0.54, 0.42]);
  return { archiveB64, ocrB64 };
}

function formatReceiptDate(dateObj) {
  return dateObj.toLocaleDateString("en-US", { month: "short", day: "numeric", year: "numeric" });
}

function formatReceiptTime(dateObj) {
  return dateObj.toLocaleTimeString("en-US", { hour: "numeric", minute: "2-digit" });
}

function parseExifDateString(raw) {
  const m = /^(\d{4}):(\d{2}):(\d{2})\s+(\d{2}):(\d{2}):(\d{2})/.exec(String(raw || "").trim());
  if (!m) return null;
  const d = new Date(Number(m[1]), Number(m[2]) - 1, Number(m[3]), Number(m[4]), Number(m[5]), Number(m[6]));
  return Number.isNaN(d.getTime()) ? null : d;
}

function readAscii(view, offset, length) {
  let out = "";
  const end = Math.min(view.byteLength, offset + length);
  for (let i = offset; i < end; i++) {
    const code = view.getUint8(i);
    if (code === 0) break;
    out += String.fromCharCode(code);
  }
  return out;
}

function readRational(view, offset, littleEndian) {
  if (offset + 8 > view.byteLength) return null;
  const num = view.getUint32(offset, littleEndian);
  const den = view.getUint32(offset + 4, littleEndian);
  return den ? num / den : 0;
}

async function parseJpegExifMetadata(file) {
  if (!file || typeof file.arrayBuffer !== "function") return null;
  try {
    const slice = file.slice ? file.slice(0, 131072) : file;
    const buf = await slice.arrayBuffer();
    const view = new DataView(buf);
    if (view.byteLength < 12 || view.getUint16(0, false) !== 0xffd8) return null;

    let offset = 2;
    while (offset + 4 <= view.byteLength) {
      const marker = view.getUint16(offset, false);
      offset += 2;
      if (marker === 0xffda || marker === 0xffd9) break;
      const segLen = view.getUint16(offset, false);
      if (segLen < 2 || offset + segLen > view.byteLength) break;

      if (marker === 0xffe1 && segLen > 8 && readAscii(view, offset + 2, 4) === "Exif") {
        const tiffStart = offset + 8;
        if (tiffStart + 8 > view.byteLength) return null;
        const endianMark = view.getUint16(tiffStart, false);
        const le = endianMark === 0x4949;
        if (!le && endianMark !== 0x4d4d) return null;
        const firstIfdOffset = view.getUint32(tiffStart + 4, le);

        let dateObj = null;
        let exifIfdPtr = null;
        let gpsIfdPtr = null;

        const scanIfd = (ifdRelOffset, onEntry) => {
          const base = tiffStart + ifdRelOffset;
          if (base + 2 > view.byteLength) return;
          const count = view.getUint16(base, le);
          for (let i = 0; i < count; i++) {
            const entry = base + 2 + i * 12;
            if (entry + 12 > view.byteLength) break;
            const tag = view.getUint16(entry, le);
            const type = view.getUint16(entry + 2, le);
            const numValues = view.getUint32(entry + 4, le);
            const valOffset = entry + 8;
            onEntry(tag, type, numValues, valOffset);
          }
        };

        const readTagAscii = (numValues, valOffset) => {
          if (numValues <= 4) return readAscii(view, valOffset, numValues);
          const ptr = tiffStart + view.getUint32(valOffset, le);
          return readAscii(view, ptr, Math.min(numValues, 64));
        };

        scanIfd(firstIfdOffset, (tag, _type, numValues, valOffset) => {
          if (tag === 0x0132 && !dateObj) {
            dateObj = parseExifDateString(readTagAscii(numValues, valOffset));
          } else if (tag === 0x8769) {
            exifIfdPtr = view.getUint32(valOffset, le);
          } else if (tag === 0x8825) {
            gpsIfdPtr = view.getUint32(valOffset, le);
          }
        });

        if (exifIfdPtr) {
          scanIfd(exifIfdPtr, (tag, _type, numValues, valOffset) => {
            if (tag === 0x9003) {
              const orig = parseExifDateString(readTagAscii(numValues, valOffset));
              if (orig) dateObj = orig;
            }
          });
        }

        let latitude = null;
        let longitude = null;
        if (gpsIfdPtr) {
          let latRef = "N";
          let lngRef = "E";
          let latDms = null;
          let lngDms = null;
          scanIfd(gpsIfdPtr, (tag, _type, numValues, valOffset) => {
            if (tag === 0x0001) latRef = readTagAscii(numValues, valOffset).toUpperCase() || "N";
            if (tag === 0x0003) lngRef = readTagAscii(numValues, valOffset).toUpperCase() || "E";
            if (tag === 0x0002 && numValues >= 3) {
              const ptr = tiffStart + view.getUint32(valOffset, le);
              latDms = [
                readRational(view, ptr, le),
                readRational(view, ptr + 8, le),
                readRational(view, ptr + 16, le)
              ];
            }
            if (tag === 0x0004 && numValues >= 3) {
              const ptr = tiffStart + view.getUint32(valOffset, le);
              lngDms = [
                readRational(view, ptr, le),
                readRational(view, ptr + 8, le),
                readRational(view, ptr + 16, le)
              ];
            }
          });
          if (latDms && lngDms && latDms.every((n) => typeof n === "number") && lngDms.every((n) => typeof n === "number")) {
            let lat = latDms[0] + latDms[1] / 60 + latDms[2] / 3600;
            let lng = lngDms[0] + lngDms[1] / 60 + lngDms[2] / 3600;
            if (latRef === "S") lat = -lat;
            if (lngRef === "W") lng = -lng;
            if (Number.isFinite(lat) && Number.isFinite(lng) && Math.abs(lat) <= 90 && Math.abs(lng) <= 180) {
              latitude = lat;
              longitude = lng;
            }
          }
        }

        return { dateObj, latitude, longitude };
      }

      offset += segLen;
    }
  } catch {
    // Non-JPEG or stripped EXIF
  }
  return null;
}

async function fetchBrowserGeolocation({ promptIfNeeded = false } = {}) {
  if (!navigator.geolocation) return null;
  if (!promptIfNeeded) {
    try {
      if (!navigator.permissions?.query) return null;
      const perm = await navigator.permissions.query({ name: "geolocation" });
      if (perm.state !== "granted") return null;
    } catch {
      return null;
    }
  }
  return new Promise((resolve) => {
    navigator.geolocation.getCurrentPosition(
      (pos) => {
        const lat = pos.coords?.latitude;
        const lng = pos.coords?.longitude;
        if (Number.isFinite(lat) && Number.isFinite(lng) && Math.abs(lat) <= 90 && Math.abs(lng) <= 180) {
          resolve({
            latitude: lat,
            longitude: lng,
            locationLabel: `${lat.toFixed(4)}, ${lng.toFixed(4)}`
          });
        } else {
          resolve(null);
        }
      },
      () => resolve(null),
      { enableHighAccuracy: false, timeout: 6000, maximumAge: 600000 }
    );
  });
}

async function extractReceiptMetadataWeb(file, { promptGeo = false } = {}) {
  const exif = file ? await parseJpegExifMetadata(file) : null;
  const dateFromExif = Boolean(exif?.dateObj);
  const effectiveDate = exif?.dateObj || (file?.lastModified ? new Date(file.lastModified) : new Date());
  const dateLabel = formatReceiptDate(effectiveDate);
  const timeLabel = formatReceiptTime(effectiveDate);

  let latitude = exif?.latitude ?? null;
  let longitude = exif?.longitude ?? null;
  let locationLabel =
    latitude !== null && longitude !== null ? `${latitude.toFixed(4)}, ${longitude.toFixed(4)}` : null;

  if (latitude === null) {
    const geo = await fetchBrowserGeolocation({ promptIfNeeded: promptGeo });
    if (geo) {
      latitude = geo.latitude;
      longitude = geo.longitude;
      locationLabel = geo.locationLabel;
    }
  }

  return {
    dateLabel,
    timeLabel,
    locationLabel,
    latitude,
    longitude,
    dateFromExif
  };
}

function getReceiptAiModel() {
  if (receiptAiModel) return receiptAiModel;
  if (!firebaseApp) {
    throw new Error("Firebase is not initialized yet.");
  }
  const ai = getAI(firebaseApp, { backend: new GoogleAIBackend() });
  const receiptSchema = Schema.object({
    properties: {
      merchant: Schema.string({ description: "Store or merchant name" }),
      title: Schema.string({ description: "Short 2-4 word expense title" }),
      totalAmount: Schema.number({ description: "Final grand total paid" }),
      category: Schema.enumString({
        enum: ["HOUSE_RENT", "ELECTRICITY", "INTERNET", "FOOD_GROCERIES", "OTHER"],
        description: "Expense category"
      }),
      purchaseDate: Schema.string({
        description: "Printed receipt date formatted like Nov 28, 2026",
        nullable: true
      }),
      purchaseTime: Schema.string({
        description: "Printed receipt time formatted like 2:45 PM",
        nullable: true
      }),
      storeLocation: Schema.string({
        description: "Printed city, neighborhood, or short store address",
        nullable: true
      }),
      items: Schema.array({
        items: Schema.object({
          properties: {
            name: Schema.string({ description: "Short item name" }),
            price: Schema.number({ description: "Item price" })
          }
        }),
        description: "Up to 15 main line items on receipt"
      })
    },
    optionalProperties: ["purchaseDate", "purchaseTime", "storeLocation", "items"]
  });

  receiptAiModel = getGenerativeModel(ai, {
    model: "gemini-3.5-flash-lite",
    generationConfig: {
      temperature: 0.0,
      maxOutputTokens: 384,
      responseMimeType: "application/json",
      responseSchema: receiptSchema
    }
  });
  return receiptAiModel;
}

async function analyzeReceiptWithGeminiWeb(base64Jpeg) {
  const model = getReceiptAiModel();
  const prompt =
    "Fast receipt OCR. Return merchant, short title, grand totalAmount, " +
    "category (HOUSE_RENT, ELECTRICITY, INTERNET, FOOD_GROCERIES, OTHER), " +
    "optional purchaseDate, purchaseTime, storeLocation, and up to 8 main items.";

  let timeoutId;
  const timeoutPromise = new Promise((_, reject) => {
    timeoutId = setTimeout(
      () => reject(new Error("Receipt OCR timed out. Tap Re-scan OCR or enter the total manually.")),
      30000
    );
  });

  try {
    const result = await Promise.race([
      model.generateContent([
        prompt,
        { inlineData: { data: base64Jpeg, mimeType: "image/jpeg" } }
      ]),
      timeoutPromise
    ]);
    const rawText = String(result?.response?.text?.() || "").trim();
    if (!rawText) {
      throw new Error("OCR returned an empty response for this receipt.");
    }
    const cleanJson = rawText.startsWith("```")
      ? rawText.replace(/^```(?:json)?\s*/i, "").replace(/\s*```$/, "").trim()
      : rawText;
    const parsed = JSON.parse(cleanJson);
    const merchant = String(parsed.merchant || "").trim().slice(0, 100);
    const title = String(parsed.title || "").trim().slice(0, 100) || merchant || "Shared Purchase";
    const totalNum = typeof parsed.totalAmount === "number"
      ? parsed.totalAmount
      : Number(String(parsed.totalAmount || "").replace(/[^0-9.-]/g, ""));
    const totalCents = Number.isFinite(totalNum) && totalNum > 0 ? Math.round(totalNum * 100) : 0;
    const validCat = CATEGORIES.some((c) => c.id === parsed.category) ? parsed.category : "FOOD_GROCERIES";
    const cleanOpt = (v, max) => {
      const s = String(v || "").trim();
      return s && s.toLowerCase() !== "null" ? s.slice(0, max) : null;
    };
    const purchaseDate = cleanOpt(parsed.purchaseDate, 80);
    const purchaseTime = cleanOpt(parsed.purchaseTime, 40);
    const storeLocation = cleanOpt(parsed.storeLocation, 140);
    const lineItems = Array.isArray(parsed.items)
      ? parsed.items
          .slice(0, 10)
          .map((item) => {
            const name = String(item?.name || "").trim().slice(0, 80);
            const priceNum = typeof item?.price === "number"
              ? item.price
              : Number(String(item?.price || "").replace(/[^0-9.-]/g, ""));
            const amountCents = Number.isFinite(priceNum) && priceNum >= 0 ? Math.round(priceNum * 100) : 0;
            return name ? { name, amountCents } : null;
          })
          .filter(Boolean)
      : [];

    return {
      title,
      merchant,
      totalCents,
      category: validCat,
      purchaseDate,
      purchaseTime,
      storeLocation,
      lineItems
    };
  } finally {
    clearTimeout(timeoutId);
  }
}

function buildOptionalReceiptMetadataPayload(metadata) {
  if (!metadata) return {};
  const extra = {};
  if (metadata.dateLabel && String(metadata.dateLabel).trim()) {
    extra.receiptDateLabel = String(metadata.dateLabel).trim().slice(0, 80);
  }
  if (metadata.timeLabel && String(metadata.timeLabel).trim()) {
    extra.receiptTimeLabel = String(metadata.timeLabel).trim().slice(0, 40);
  }
  if (metadata.locationLabel && String(metadata.locationLabel).trim()) {
    extra.receiptLocationLabel = String(metadata.locationLabel).trim().slice(0, 160);
  }
  if (typeof metadata.latitude === "number" && Number.isFinite(metadata.latitude) && Math.abs(metadata.latitude) <= 90) {
    extra.receiptLatitude = metadata.latitude;
  }
  if (typeof metadata.longitude === "number" && Number.isFinite(metadata.longitude) && Math.abs(metadata.longitude) <= 180) {
    extra.receiptLongitude = metadata.longitude;
  }
  return extra;
}

async function saveExpenseWeb({
  title,
  merchant,
  category,
  totalCents,
  paidByMemberId,
  note,
  splitRentAndElectricity,
  receiptBase64,
  lineItems,
  metadata
}) {
  const hh = state.household;
  if (!hh) throw new Error("No household loaded.");
  const actorId = activeActorId();
  const ids = Object.keys(hh.members || {});
  const monthKey = state.selectedMonthKey;
  const hasReceipt = Boolean(receiptBase64 && receiptBase64.length > 0);
  const safeMerchant = String(merchant || "").trim().slice(0, 120);
  const metaPayload = hasReceipt ? buildOptionalReceiptMetadataPayload(metadata) : {};

  if (splitRentAndElectricity && category === "HOUSE_RENT" && hh.rentIncludesElectricity !== false) {
    const fixedRent = effectiveFixedRentCents(hh, state.recurringBills);
    const elecCents = totalCents - fixedRent;
    if (elecCents <= 0) {
      throw new Error(`Combined total must exceed fixed rent (${formatMoney(fixedRent, hh.currencySymbol)}).`);
    }
    const batch = writeBatch(db);
    const rentAlreadyExists = state.expenses.some(
      (e) => e.monthKey === monthKey && e.category === "HOUSE_RENT"
    );
    let receiptTargetRef = null;
    if (!rentAlreadyExists) {
      const rentRef = doc(collection(db, "households", hh.id, "expenses"));
      receiptTargetRef = rentRef;
      batch.set(rentRef, {
        title: "House Rent",
        merchant: safeMerchant,
        category: "HOUSE_RENT",
        monthKey,
        totalCents: fixedRent,
        paidByMemberId,
        splitType: "EQUAL",
        splits: computeEqualSplits(fixedRent, ids),
        note: "Fixed monthly house rent (auto-split)",
        hasReceipt,
        ...(hasReceipt ? metaPayload : {}),
        accessCode: hh.inviteCode,
        memberUids: hh.memberUids,
        createdByUid: actorId,
        createdAt: serverTimestamp(),
        updatedAt: serverTimestamp()
      });
    }
    const elecRef = doc(collection(db, "households", hh.id, "expenses"));
    const attachReceiptToElec = hasReceipt && rentAlreadyExists;
    if (attachReceiptToElec) receiptTargetRef = elecRef;
    batch.set(elecRef, {
      title: "Room Electricity",
      merchant: safeMerchant,
      category: "ELECTRICITY",
      monthKey,
      totalCents: elecCents,
      paidByMemberId,
      splitType: "EQUAL",
      splits: computeEqualSplits(elecCents, ids),
      note: note?.trim().slice(0, 300) || `Auto-split from ${formatMoney(totalCents, hh.currencySymbol)} total bill`,
      hasReceipt: attachReceiptToElec,
      ...(attachReceiptToElec ? metaPayload : {}),
      accessCode: hh.inviteCode,
      memberUids: hh.memberUids,
      createdByUid: actorId,
      createdAt: serverTimestamp(),
      updatedAt: serverTimestamp()
    });
    if (hasReceipt && receiptTargetRef) {
      batch.set(doc(db, "households", hh.id, "receipts", receiptTargetRef.id), {
        expenseId: receiptTargetRef.id,
        imageBase64: receiptBase64.slice(0, 540000),
        mimeType: "image/jpeg",
        accessCode: hh.inviteCode,
        memberUids: hh.memberUids,
        uploadedByUid: actorId,
        createdAt: serverTimestamp()
      });
    }
    if (receiptTargetRef) {
      locallyCreatedExpenseIds.add(receiptTargetRef.id);
    }
    locallyCreatedExpenseIds.add(elecRef.id);
    appendExpenseNudgesToBatch(
      batch,
      hh,
      actorId,
      elecRef.id,
      paidByMemberId,
      !rentAlreadyExists ? "House Rent & Room Electricity" : "Room Electricity",
      !rentAlreadyExists ? totalCents : elecCents
    );
    await batch.commit();
    showToast(`Split: Rent ${formatMoney(fixedRent, hh.currencySymbol)} + Electricity ${formatMoney(elecCents, hh.currencySymbol)}`);
    return;
  }

  const expRef = doc(collection(db, "households", hh.id, "expenses"));
  const resolvedTitle = title.trim().slice(0, 120) || safeMerchant || "Expense";
  const payload = {
    title: resolvedTitle,
    merchant: safeMerchant,
    category,
    monthKey,
    totalCents,
    paidByMemberId,
    splitType: "EQUAL",
    splits: computeEqualSplits(totalCents, ids),
    hasReceipt,
    ...metaPayload,
    accessCode: hh.inviteCode,
    memberUids: hh.memberUids,
    createdByUid: actorId,
    createdAt: serverTimestamp(),
    updatedAt: serverTimestamp()
  };
  if (note && note.trim()) payload.note = note.trim().slice(0, 300);
  if (Array.isArray(lineItems) && lineItems.length > 0) {
    payload.lineItems = lineItems.slice(0, 50).map((item) => ({
      name: String(item.name || "").trim().slice(0, 80),
      amountCents: Math.max(0, Math.round(Number(item.amountCents || 0)))
    }));
  }

  const batch = writeBatch(db);
  batch.set(expRef, payload);
  if (hasReceipt) {
    batch.set(doc(db, "households", hh.id, "receipts", expRef.id), {
      expenseId: expRef.id,
      imageBase64: receiptBase64.slice(0, 540000),
      mimeType: "image/jpeg",
      accessCode: hh.inviteCode,
      memberUids: hh.memberUids,
      uploadedByUid: actorId,
      createdAt: serverTimestamp()
    });
  }
  locallyCreatedExpenseIds.add(expRef.id);
  appendExpenseNudgesToBatch(
    batch,
    hh,
    actorId,
    expRef.id,
    paidByMemberId,
    resolvedTitle,
    totalCents
  );
  await batch.commit();
  showToast(hasReceipt ? "Expense & scanned receipt saved!" : "Expense saved & synced!");
}

async function openReceiptViewerWeb(expense) {
  const hh = state.household;
  if (!hh) return;
  state.receiptModal = { title: expense.title, loading: true, base64: null, mimeType: "image/jpeg", error: null };
  state.modal = "receipt";
  render();
  try {
    const snap = await getDoc(doc(db, "households", hh.id, "receipts", expense.id));
    if (!snap.exists()) {
      state.receiptModal = { title: expense.title, loading: false, base64: null, mimeType: "image/jpeg", error: "Receipt photo was not found." };
    } else {
      const data = snap.data();
      const rawB64 = String(data.imageBase64 || "").replace(/\s+/g, "");
      const safeMime = ["image/jpeg", "image/png", "image/webp"].includes(data.mimeType) ? data.mimeType : "image/jpeg";
      if (!rawB64 || !/^[A-Za-z0-9+/=]+$/.test(rawB64)) {
        state.receiptModal = { title: expense.title, loading: false, base64: null, mimeType: safeMime, error: "Invalid receipt image format." };
      } else {
        state.receiptModal = { title: expense.title, loading: false, base64: rawB64, mimeType: safeMime, error: null };
      }
    }
  } catch (err) {
    state.receiptModal = { title: expense.title, loading: false, base64: null, mimeType: "image/jpeg", error: err.message || "Could not load receipt photo." };
  }
  render();
}

async function recordSettlementWeb(transfer, amountCents, note) {
  const hh = state.household;
  if (!hh) return;
  const payload = {
    fromMemberId: transfer.fromMemberId,
    toMemberId: transfer.toMemberId,
    amountCents,
    monthKey: state.selectedMonthKey,
    accessCode: hh.inviteCode,
    memberUids: hh.memberUids,
    recordedByUid: activeActorId(),
    createdAt: serverTimestamp()
  };
  if (note && note.trim()) payload.note = note.trim().slice(0, 200);
  await addDoc(collection(db, "households", hh.id, "settlements"), payload);
  showToast("Zelle payment recorded!");
}

async function deleteExpenseWeb(expense) {
  if (!state.household) return;
  const batch = writeBatch(db);
  batch.delete(doc(db, "households", state.household.id, "expenses", expense.id));
  if (expense.hasReceipt) {
    batch.delete(doc(db, "households", state.household.id, "receipts", expense.id));
  }
  await batch.commit();
  showToast("Expense removed");
}

async function kickRoommateWeb(member) {
  const hh = state.household;
  if (!hh || !isHouseOwnerSession()) return;
  if (member.memberId === hh.createdByUid) {
    showToast("The homeowner cannot be kicked.");
    return;
  }
  const updates = {
    [`members.${member.memberId}`]: deleteField(),
    updatedAt: serverTimestamp()
  };
  if (member.linkedUid && member.linkedUid !== hh.createdByUid) {
    updates.memberUids = arrayRemove(member.linkedUid);
  }
  await updateDoc(doc(db, "households", hh.id), updates);
  showToast(`Removed ${member.name} permanently from ${hh.name}.`);
}

async function leaveOrDeleteHousePermanentlyWeb() {
  const hh = state.household;
  if (!hh) return;
  const hhRef = doc(db, "households", hh.id);

  if (!state.firebaseUser && state.roommateSession) {
    const myMemberId = state.roommateSession.memberId;
    if (hh.members?.[myMemberId] && myMemberId !== hh.createdByUid) {
      await updateDoc(hhRef, {
        [`members.${myMemberId}`]: deleteField(),
        updatedAt: serverTimestamp()
      });
    }
    clearSubscriptions();
    saveRoommateSession(null);
    state.household = null;
    state.expenses = [];
    state.settlements = [];
    state.recurringBills = [];
    state.authView = "main";
    showToast(`You permanently left ${hh.name}.`);
    render();
    return;
  }

  if (state.firebaseUser) {
    const uid = state.firebaseUser.uid;
    const userRef = doc(db, "users", uid);
    const batch = writeBatch(db);
    if (uid === hh.createdByUid) {
      if (hh.inviteCode) {
        batch.delete(doc(db, "inviteCodes", hh.inviteCode));
      }
      batch.delete(hhRef);
      batch.update(userRef, { householdId: null, updatedAt: serverTimestamp() });
      await batch.commit();
      state.household = null;
      state.expenses = [];
      state.settlements = [];
      state.recurringBills = [];
      showToast(`Deleted "${hh.name}" permanently.`);
      render();
    } else {
      batch.update(hhRef, {
        memberUids: arrayRemove(uid),
        [`members.${uid}`]: deleteField(),
        updatedAt: serverTimestamp()
      });
      batch.update(userRef, { householdId: null, updatedAt: serverTimestamp() });
      await batch.commit();
      state.household = null;
      state.expenses = [];
      state.settlements = [];
      state.recurringBills = [];
      showToast(`You permanently left "${hh.name}".`);
      render();
    }
  }
}

async function exitSession() {
  stopActiveCamera();
  clearSubscriptions();
  if (state.firebaseUser) {
    await signOut(auth);
  }
  saveRoommateSession(null);
  state.household = null;
  state.userProfile = null;
  state.expenses = [];
  state.settlements = [];
  state.recurringBills = [];
  state.authView = "main";
  render();
}

// --- SAFE DOM BUILDER (Zero innerHTML with untrusted data) ---
function el(tag, attrs = {}, children = []) {
  const node = document.createElement(tag);
  for (const [k, v] of Object.entries(attrs)) {
    if (v === undefined || v === null || v === false) continue;
    if (k === "class") node.className = v;
    else if (k === "text") node.textContent = String(v);
    else if (k.startsWith("on") && typeof v === "function") {
      node.addEventListener(k.slice(2).toLowerCase(), v);
    } else if (k === "value") {
      node.value = v;
    } else if (k === "checked") {
      node.checked = Boolean(v);
    } else if (k === "disabled") {
      node.disabled = Boolean(v);
    } else {
      node.setAttribute(k, String(v));
    }
  }
  const list = Array.isArray(children) ? children : [children];
  for (const c of list) {
    if (c === null || c === undefined || c === false) continue;
    node.appendChild(typeof c === "string" ? document.createTextNode(c) : c);
  }
  return node;
}

function renderConfigSetup() {
  const cfg = loadEffectiveFirebaseConfig();
  const apiKeyInput = el("input", {
    class: "input mono",
    placeholder: "Paste Firebase Web apiKey",
    value: cfg.apiKey.startsWith("YOUR_") ? "" : cfg.apiKey
  });
  const appIdInput = el("input", {
    class: "input mono",
    placeholder: "Paste Firebase Web appId (1:381554620767:web:...)",
    value: cfg.appId.startsWith("YOUR_") ? "" : cfg.appId
  });

  return el("div", { class: "auth-shell" }, [
    el("div", { class: "row" }, [
      el("span", { class: "brand-badge", text: "R" }),
      el("div", {}, [
        el("h1", { class: "title-lg", text: "RoomLedger Web" }),
        el("p", { class: "muted", text: "Connect to your Android Firebase backend" })
      ])
    ]),
    el("div", { class: "card col" }, [
      el("h2", { class: "title-md", text: "One-Time Firebase Web Setup" }),
      el("p", {
        class: "muted",
        text: `Project "${cfg.projectId}" and database "${cfg.databaseId}" are already pre-configured. Add a Web App in Firebase Console -> Project Settings -> Your Apps, then paste your Web apiKey and appId below (or edit firebase-config.js before deploying).`
      }),
      el("div", { class: "field" }, [el("label", { text: "Firebase Web API Key" }), apiKeyInput]),
      el("div", { class: "field" }, [el("label", { text: "Firebase Web App ID" }), appIdInput]),
      el("button", {
        class: "btn btn-primary btn-full",
        text: "Connect & Launch RoomLedger",
        onClick: () => {
          const apiKey = apiKeyInput.value.trim();
          const appId = appIdInput.value.trim();
          if (!apiKey || !appId) {
            showToast("Please enter both apiKey and appId.");
            return;
          }
          localStorage.setItem(WEB_CONFIG_OVERRIDE_KEY, JSON.stringify({ apiKey, appId }));
          window.location.reload();
        }
      })
    ])
  ]);
}

function renderAuthMain() {
  return el("div", { class: "auth-shell" }, [
    el("div", { class: "row-between" }, [
      el("div", { class: "row" }, [
        el("span", { class: "brand-badge", text: "R" }),
        el("h1", { class: "title-lg", text: "RoomLedger" })
      ]),
      el("button", {
        class: "btn btn-outline",
        text: state.theme === "light" ? "Dark Mode" : "Light Mode",
        onClick: () => {
          applyTheme(state.theme === "light" ? "dark" : "light");
          render();
        }
      })
    ]),
    el("div", { class: "hero-card" }, [
      el("span", { class: "label-xs", text: "ANDROID + WEB LIVE SYNC", style: "color:#cbd2dc" }),
      el("h2", { class: "title-lg", text: "Shared monthly rent, electricity & groceries", style: "color:#fff" }),
      el("span", { class: "hero-pill", text: "Protected by Google (Gmail) & Firebase Auth" })
    ]),
    state.prefillCode
      ? el("div", {
          class: "banner banner-info",
          text: `Invite code ${state.prefillCode} detected — sign in with Google (Gmail) or Email to join this room securely.`
        })
      : null,
    state.authError ? el("div", { class: "banner banner-error", text: state.authError }) : null,
    el("div", { class: "card col" }, [
      el("h2", { class: "title-md", text: "Sign in to Continue" }),
      el("p", {
        class: "muted",
        text: "Required for both homeowners and roommates to protect shared expenses, receipt photos, and Zelle settlements."
      }),
      el("button", {
        class: "btn btn-primary btn-full",
        text: state.authBusy ? "Signing in..." : "Continue with Google (Gmail)",
        disabled: state.authBusy,
        onClick: async () => {
          state.authError = null;
          state.authBusy = true;
          render();
          try {
            await signInWithPopup(auth, new GoogleAuthProvider());
          } catch (err) {
            state.authError = err.message || "Google sign-in failed.";
          } finally {
            state.authBusy = false;
            render();
          }
        }
      }),
      el("button", {
        class: "btn btn-tonal btn-full",
        text: "Sign in with Email",
        disabled: state.authBusy,
        onClick: () => {
          state.authError = null;
          state.authInfo = null;
          state.authView = "email";
          render();
        }
      })
    ]),
    el("div", { class: "banner banner-info", text: "Joining a roommate's house? Sign in with Gmail or Email first, then enter the Homeowner Code on the next screen." })
  ]);
}

function renderEmailAuthPage() {
  const isSignup = state.emailMode === "signup";
  const nameInput = el("input", { class: "input", placeholder: "e.g., Sajib or Alif", maxlength: "80" });
  const emailInput = el("input", { class: "input", type: "email", placeholder: "you@gmail.com", maxlength: "160" });
  const passInput = el("input", {
    class: "input",
    type: "password",
    placeholder: isSignup ? "At least 6 characters" : "Enter your password",
    maxlength: "128"
  });

  return el("div", { class: "auth-shell" }, [
    el("div", { class: "row" }, [
      el("button", {
        class: "btn btn-icon",
        text: "←",
        "aria-label": "Back",
        onClick: () => {
          state.authError = null;
          state.authInfo = null;
          state.authView = "main";
          render();
        }
      }),
      el("div", {}, [
        el("h1", { class: "title-lg", text: isSignup ? "Create Account" : "Email Sign-In" }),
        el("p", { class: "muted", text: "RoomLedger · For homeowners & roommates" })
      ])
    ]),
    state.authError ? el("div", { class: "banner banner-error", text: state.authError }) : null,
    state.authInfo ? el("div", { class: "banner banner-info", text: state.authInfo }) : null,
    el("div", { class: "card col" }, [
      el("div", { class: "chip-row" }, [
        el("button", {
          class: `chip ${!isSignup ? "active" : ""}`,
          text: "Sign In",
          onClick: () => { state.emailMode = "signin"; state.authError = null; state.authInfo = null; render(); }
        }),
        el("button", {
          class: `chip ${isSignup ? "active" : ""}`,
          text: "Create Account",
          onClick: () => { state.emailMode = "signup"; state.authError = null; state.authInfo = null; render(); }
        })
      ]),
      isSignup ? el("div", { class: "field" }, [el("label", { text: "Your Name" }), nameInput]) : null,
      el("div", { class: "field" }, [el("label", { text: "Email Address" }), emailInput]),
      el("div", { class: "field" }, [el("label", { text: "Password" }), passInput]),
      !isSignup
        ? el("div", { class: "row", style: "justify-content:flex-end" }, [
            el("button", {
              class: "btn btn-ghost",
              text: "Forgot password?",
              onClick: async () => {
                const email = emailInput.value.trim();
                if (!email) {
                  state.authError = "Enter your email address first.";
                  render();
                  return;
                }
                state.authError = null;
                try {
                  await sendPasswordResetEmail(auth, email);
                } catch {
                  // Do not reveal account existence
                }
                state.authInfo = `If an account exists for ${email}, a password reset link has been sent.`;
                render();
              }
            })
          ])
        : null,
      el("button", {
        class: "btn btn-primary btn-full",
        text: state.authBusy ? "Please wait..." : isSignup ? "Create Account" : "Sign in with Email",
        disabled: state.authBusy,
        onClick: async () => {
          const email = emailInput.value.trim();
          const pass = passInput.value;
          if (!email || !pass) {
            state.authError = "Enter your email and password.";
            render();
            return;
          }
          state.authError = null;
          state.authInfo = null;
          state.authBusy = true;
          render();
          try {
            if (isSignup) {
              if (pass.length < 6) throw new Error("Password must be at least 6 characters.");
              const cred = await createUserWithEmailAndPassword(auth, email, pass);
              const cleanName = nameInput.value.trim().slice(0, 80) || email.split("@")[0];
              if (cred.user && cleanName) {
                await updateProfile(cred.user, { displayName: cleanName });
              }
            } else {
              await signInWithEmailAndPassword(auth, email, pass);
            }
          } catch (err) {
            state.authError = err.message || "Authentication failed.";
          } finally {
            state.authBusy = false;
            render();
          }
        }
      })
    ]),
    el("button", {
      class: "btn btn-ghost",
      text: "Back to Google Sign-In",
      onClick: () => { state.authView = "main"; render(); }
    })
  ]);
}

function renderOnboarding() {
  const user = state.firebaseUser;
  const providerInfo = getAuthProviderInfo(user);
  const defaultName = (state.userProfile?.displayName || user?.displayName || user?.email?.split("@")[0] || "").trim();
  const isJoinMode = state.onboardingMode !== "create";

  const codeInput = el("input", {
    class: "input mono",
    placeholder: "e.g., MARFA924",
    maxlength: "10",
    value: state.prefillCode
  });
  codeInput.addEventListener("input", () => {
    codeInput.value = codeInput.value.toUpperCase().replace(/[^A-Z0-9]/g, "").slice(0, 10);
    state.prefillCode = codeInput.value;
  });
  const joinNameInput = el("input", {
    class: "input",
    placeholder: "e.g., Alif or Moudud",
    maxlength: "60",
    value: defaultName
  });

  const roomInput = el("input", { class: "input", placeholder: "e.g., MARFA or Apt 4B", maxlength: "60" });
  const rmInput = el("input", { class: "input", placeholder: "e.g., Alif, Moudud" });
  const curInput = el("input", { class: "input", value: "$", maxlength: "4", style: "max-width:120px" });

  return el("div", { class: "auth-shell" }, [
    el("div", { class: "row-between" }, [
      el("div", {}, [
        el("span", { class: "label-xs", text: `SIGNED IN VIA ${providerInfo.label.toUpperCase()}` }),
        el("h1", { class: "title-lg", text: `Welcome, ${defaultName || "Friend"}` }),
        user?.email ? el("p", { class: "muted", text: user.email }) : null
      ]),
      el("button", { class: "btn btn-ghost", text: "Sign Out", onClick: exitSession })
    ]),
    el("div", { class: "chip-row" }, [
      el("button", {
        class: `chip ${isJoinMode ? "active" : ""}`,
        text: "Join a Home",
        onClick: () => { state.onboardingMode = "join"; render(); }
      }),
      el("button", {
        class: `chip ${!isJoinMode ? "active" : ""}`,
        text: "Create Home",
        onClick: () => { state.onboardingMode = "create"; render(); }
      })
    ]),
    isJoinMode
      ? el("div", { class: "card col" }, [
          el("h2", { class: "title-md", text: "Join with Homeowner Code" }),
          el("p", {
            class: "muted",
            text: "Enter the Homeowner Code shared by your roommate to link your verified account to the household ledger."
          }),
          el("div", { class: "field" }, [el("label", { text: "Homeowner Code" }), codeInput]),
          el("div", { class: "field" }, [el("label", { text: "Display Name in Household" }), joinNameInput]),
          el("button", {
            class: "btn btn-primary btn-full",
            text: state.authBusy ? "Joining..." : "Join Household",
            disabled: state.authBusy,
            onClick: async () => {
              state.authBusy = true;
              render();
              try {
                await joinHouseholdAuthenticatedWeb(codeInput.value, joinNameInput.value);
              } catch (err) {
                showToast(err.message || "Could not join household.");
              } finally {
                state.authBusy = false;
                render();
              }
            }
          })
        ])
      : el("div", { class: "card col" }, [
          el("h2", { class: "title-md", text: "Create Your Household" }),
          el("p", {
            class: "muted",
            text: "Creates your live Firestore household synced with the Android app (includes fixed House Rent and Internet)."
          }),
          el("div", { class: "field" }, [el("label", { text: "Household Name" }), roomInput]),
          el("div", { class: "field" }, [el("label", { text: "Roommates (optional, comma-separated)" }), rmInput]),
          el("div", { class: "field" }, [el("label", { text: "Currency Symbol" }), curInput]),
          el("button", {
            class: "btn btn-primary btn-full",
            text: state.authBusy ? "Creating..." : "Create Home & Get Code",
            disabled: state.authBusy,
            onClick: async () => {
              state.authBusy = true;
              render();
              try {
                await createHouseholdWeb(roomInput.value, rmInput.value, curInput.value);
              } catch (err) {
                showToast(err.message || "Could not create household.");
              } finally {
                state.authBusy = false;
                render();
              }
            }
          })
        ])
  ]);
}

function renderAddExpenseModal() {
  const hh = state.household;
  const sym = hh.currencySymbol || "$";
  const members = memberList(hh);
  const myId = activeActorId();
  const canCombined = hh.rentIncludesElectricity !== false && (isHouseOwnerSession() || hh.allowRoommatesRentSplit !== false);
  const fixedRent = effectiveFixedRentCents(hh, state.recurringBills);

  let selectedCategory = "FOOD_GROCERIES";
  let combinedMode = false;
  let receiptBase64 = null;
  let ocrBase64 = null;
  let scannedLineItems = [];
  let receiptMetadata = null;
  let aiParsedMeta = { date: null, time: null, location: null };
  let scanSeq = 0;

  const closeAddModal = () => {
    scanSeq += 1;
    stopActiveCamera();
    state.modal = null;
    render();
  };

  const titleInput = el("input", { class: "input", placeholder: "e.g., Walmart Groceries" });
  const merchantInput = el("input", { class: "input", placeholder: "e.g., Walmart, Costco, ConEd" });
  const amountInput = el("input", { class: "input mono", placeholder: "e.g., 42.50 or 6+6.5" });
  const noteInput = el("input", { class: "input", placeholder: "Optional note" });
  const payerSelect = el("select", { class: "select" }, members.map((m) =>
    el("option", { value: m.memberId, text: m.name, selected: m.memberId === myId })
  ));

  const previewBox = el("div", { class: "banner banner-info hidden" });
  const combinedCheckbox = el("input", { type: "checkbox" });
  const combinedWrap = el("label", { class: "row hidden", style: "font-size:13px;cursor:pointer" }, [
    combinedCheckbox,
    el("span", { text: `Split automatically: Fixed Rent (${formatMoney(fixedRent, sym)}) + rest as Room Electricity` })
  ]);

  const catSelect = el("select", { class: "select" }, CATEGORIES.map((c) =>
    el("option", { value: c.id, text: c.label, selected: c.id === selectedCategory })
  ));

  const cameraFileInput = el("input", {
    type: "file",
    accept: "image/*",
    capture: "environment",
    class: "hidden"
  });
  const galleryFileInput = el("input", {
    type: "file",
    accept: "image/*",
    class: "hidden"
  });

  const receiptStatusText = el("div", {
    class: "muted",
    text: "Take a photo or upload a receipt — fast OCR auto-fills total, merchant, date, time & location."
  });
  const aiStatusContainer = el("div", { class: "hidden" });
  const metadataContainer = el("div", { class: "meta-strip hidden" });
  const lineItemsContainer = el("div", { class: "item-chip-list hidden" });

  const receiptImgEl = el("img", { class: "receipt-preview-img", alt: "Receipt photo preview — click to enlarge" });
  const receiptClickBox = el("div", {
    class: "receipt-click-box",
    title: "Click to enlarge receipt",
    onClick: () => {
      if (receiptImgEl.src) {
        openEnlargedReceiptLightbox(receiptImgEl.src, titleInput.value.trim() || "Receipt Preview");
      }
    }
  }, [
    receiptImgEl,
    el("span", { class: "receipt-enlarge-hint", text: "⤢ Click to enlarge" })
  ]);
  const receiptPreviewWrap = el("div", { class: "receipt-preview-wrap hidden" }, [
    receiptClickBox,
    el("div", { class: "row-between", style: "padding:8px 10px" }, [
      el("span", { class: "label-xs", text: "RECEIPT READY" }),
      el("div", { class: "row" }, [
        el("button", {
          class: "btn btn-tonal btn-sm",
          text: "Re-scan OCR",
          onClick: () => {
            if (ocrBase64 || receiptBase64) runAiScanOnReceipt(ocrBase64 || receiptBase64, scanSeq);
          }
        }),
        el("button", {
          class: "btn btn-ghost btn-sm",
          text: "Remove",
          onClick: () => {
            scanSeq += 1;
            receiptBase64 = null;
            ocrBase64 = null;
            scannedLineItems = [];
            receiptMetadata = null;
            aiParsedMeta = { date: null, time: null, location: null };
            receiptImgEl.removeAttribute("src");
            receiptPreviewWrap.classList.add("hidden");
            aiStatusContainer.classList.add("hidden");
            aiStatusContainer.replaceChildren();
            metadataContainer.classList.add("hidden");
            metadataContainer.replaceChildren();
            lineItemsContainer.classList.add("hidden");
            lineItemsContainer.replaceChildren();
            receiptStatusText.textContent = "Take a photo or upload a receipt — fast OCR auto-fills total, merchant, date, time & location.";
          }
        })
      ])
    ])
  ]);

  function renderMetadataStrip() {
    metadataContainer.replaceChildren();
    if (!receiptMetadata) {
      metadataContainer.classList.add("hidden");
      return;
    }
    const dtText = [receiptMetadata.dateLabel, receiptMetadata.timeLabel].filter(Boolean).join(" · ") || "Captured just now";
    const locText = receiptMetadata.locationLabel || "Location tag unavailable";
    metadataContainer.appendChild(
      el("div", { class: "meta-line" }, [
        el("span", { text: `Date & Time: ${dtText}` })
      ])
    );
    const locRowChildren = [
      el("span", { class: "muted", text: `Location: ${locText}` })
    ];
    if (receiptMetadata.latitude === null && navigator.geolocation) {
      locRowChildren.push(
        el("button", {
          class: "btn btn-ghost btn-sm",
          text: "Tag Location",
          onClick: async () => {
            const geo = await fetchBrowserGeolocation({ promptIfNeeded: true });
            if (geo && receiptMetadata) {
              receiptMetadata = {
                ...receiptMetadata,
                latitude: geo.latitude,
                longitude: geo.longitude,
                locationLabel: receiptMetadata.locationLabel || geo.locationLabel
              };
              renderMetadataStrip();
              showToast("Location tagged from browser GPS.");
            } else {
              showToast("Could not access browser location.");
            }
          }
        })
      );
    }
    metadataContainer.appendChild(el("div", { class: "meta-line" }, locRowChildren));
    metadataContainer.classList.remove("hidden");
  }

  function renderLineItemsStrip() {
    lineItemsContainer.replaceChildren();
    if (!scannedLineItems.length) {
      lineItemsContainer.classList.add("hidden");
      return;
    }
    for (const item of scannedLineItems.slice(0, 8)) {
      lineItemsContainer.appendChild(
        el("span", {
          class: "item-chip mono",
          text: `${item.name} · ${formatMoney(item.amountCents, sym)}`
        })
      );
    }
    if (scannedLineItems.length > 8) {
      lineItemsContainer.appendChild(
        el("span", { class: "item-chip", text: `+${scannedLineItems.length - 8} more` })
      );
    }
    lineItemsContainer.classList.remove("hidden");
  }

  function renderAiStatus(kind, message) {
    aiStatusContainer.replaceChildren();
    if (kind === "idle") {
      aiStatusContainer.classList.add("hidden");
      return;
    }
    aiStatusContainer.classList.remove("hidden");
    if (kind === "scanning") {
      aiStatusContainer.appendChild(
        el("div", { class: "banner banner-scanning" }, [
          el("span", { class: "spinner-sm" }),
          el("span", { text: message || "Running fast OCR & extracting metadata..." })
        ])
      );
    } else if (kind === "success") {
      aiStatusContainer.appendChild(
        el("div", { class: "banner banner-success", text: message })
      );
    } else if (kind === "error") {
      aiStatusContainer.appendChild(
        el("div", { class: "banner banner-error col", style: "gap:8px" }, [
          el("span", { text: message }),
          el("button", {
            class: "btn btn-outline btn-sm",
            style: "align-self:flex-start",
            text: "Retry OCR",
            onClick: () => {
              if (ocrBase64 || receiptBase64) runAiScanOnReceipt(ocrBase64 || receiptBase64, scanSeq);
            }
          })
        ])
      );
    }
  }

  async function runAiScanOnReceipt(b64, seq) {
    renderAiStatus("scanning", "Running fast OCR & extracting metadata...");
    try {
      const parsed = await analyzeReceiptWithGeminiWeb(b64);
      if (seq !== scanSeq) return;
      aiParsedMeta = {
        date: parsed.purchaseDate,
        time: parsed.purchaseTime,
        location: parsed.storeLocation
      };

      if (parsed.category) {
        catSelect.value = parsed.category;
        if (parsed.category === "HOUSE_RENT" && canCombined) combinedCheckbox.checked = true;
      }
      if (parsed.title) titleInput.value = parsed.title;
      if (parsed.merchant) merchantInput.value = parsed.merchant;
      if (parsed.totalCents > 0) {
        amountInput.value = (parsed.totalCents / 100).toFixed(2);
      }
      updateCombinedUI();

      scannedLineItems = parsed.lineItems || [];
      renderLineItemsStrip();

      const prev = receiptMetadata;
      receiptMetadata = {
        dateLabel: prev?.dateFromExif ? prev.dateLabel : (parsed.purchaseDate || prev?.dateLabel || formatReceiptDate(new Date())),
        timeLabel: prev?.dateFromExif ? prev.timeLabel : (parsed.purchaseTime || prev?.timeLabel || formatReceiptTime(new Date())),
        locationLabel: prev?.locationLabel || parsed.storeLocation || null,
        latitude: prev?.latitude ?? null,
        longitude: prev?.longitude ?? null,
        dateFromExif: Boolean(prev?.dateFromExif)
      };
      renderMetadataStrip();

      const itemSuffix = scannedLineItems.length > 0 ? ` (${scannedLineItems.length} items)` : "";
      renderAiStatus("success", `OCR auto-filled receipt details${itemSuffix}. Review or edit below.`);
    } catch (err) {
      if (seq !== scanSeq) return;
      renderAiStatus("error", err?.message || "OCR could not read this receipt. You can retry or enter details manually.");
    }
  }

  function attachAndScanReceipt({ archiveB64, ocrB64 }, sourceFile = null) {
    scanSeq += 1;
    const seq = scanSeq;
    receiptBase64 = archiveB64;
    ocrBase64 = ocrB64 || archiveB64;
    scannedLineItems = [];
    aiParsedMeta = { date: null, time: null, location: null };
    receiptImgEl.src = `data:image/jpeg;base64,${archiveB64}`;
    receiptPreviewWrap.classList.remove("hidden");
    const kb = Math.max(1, Math.round((archiveB64.length * 3) / 4 / 1024));
    receiptStatusText.textContent = `Photo attached (${kb} KB).`;

    extractReceiptMetadataWeb(sourceFile, { promptGeo: false }).then((meta) => {
      if (seq !== scanSeq) return;
      receiptMetadata = {
        dateLabel: meta.dateFromExif ? meta.dateLabel : (aiParsedMeta.date || meta.dateLabel),
        timeLabel: meta.dateFromExif ? meta.timeLabel : (aiParsedMeta.time || meta.timeLabel),
        locationLabel: meta.locationLabel || aiParsedMeta.location || receiptMetadata?.locationLabel || null,
        latitude: meta.latitude,
        longitude: meta.longitude,
        dateFromExif: meta.dateFromExif
      };
      renderMetadataStrip();
    });

    runAiScanOnReceipt(ocrBase64, seq);
  }

  const liveVideoEl = el("video", { class: "camera-video", autoplay: "", playsinline: "", muted: "" });
  const liveCameraWrap = el("div", { class: "col hidden" }, [
    el("div", { class: "camera-box" }, [liveVideoEl]),
    el("div", { class: "row" }, [
      el("button", {
        class: "btn btn-primary",
        style: "flex:1",
        text: "Capture & Run OCR",
        onClick: () => {
          try {
            const imgs = captureVideoFrameToJpegBase64(liveVideoEl);
            stopActiveCamera();
            liveCameraWrap.classList.add("hidden");
            attachAndScanReceipt(imgs, null);
          } catch (err) {
            showToast(err.message || "Could not capture photo.");
          }
        }
      }),
      el("button", {
        class: "btn btn-outline",
        text: "Cancel",
        onClick: () => {
          stopActiveCamera();
          liveCameraWrap.classList.add("hidden");
        }
      })
    ])
  ]);

  async function handleFileInputChange(inputEl) {
    const file = inputEl.files?.[0];
    inputEl.value = "";
    if (!file) return;
    receiptStatusText.textContent = "Optimizing photo...";
    try {
      const imgs = await compressImageFileToJpegBase64(file);
      attachAndScanReceipt(imgs, file);
    } catch (err) {
      receiptStatusText.textContent = "Could not process photo. Try another image.";
      showToast(err.message || "Could not process photo.");
    }
  }

  cameraFileInput.addEventListener("change", () => handleFileInputChange(cameraFileInput));
  galleryFileInput.addEventListener("change", () => handleFileInputChange(galleryFileInput));

  async function openCameraCapture() {
    // Use native camera on mobile phones for sharper autofocus & EXIF metadata on receipts
    const isMobileDevice = /Android|iPhone|iPad|iPod/i.test(navigator.userAgent || "");
    if (isMobileDevice || !navigator.mediaDevices?.getUserMedia) {
      cameraFileInput.click();
      return;
    }
    try {
      stopActiveCamera();
      const stream = await navigator.mediaDevices.getUserMedia({
        video: { facingMode: { ideal: "environment" } },
        audio: false
      });
      activeCameraStream = stream;
      liveVideoEl.srcObject = stream;
      liveCameraWrap.classList.remove("hidden");
    } catch {
      cameraFileInput.click();
    }
  }

  function updateCombinedUI() {
    selectedCategory = catSelect.value;
    const showSplit = canCombined && selectedCategory === "HOUSE_RENT";
    combinedWrap.classList.toggle("hidden", !showSplit);
    combinedMode = showSplit && combinedCheckbox.checked;
    if (combinedMode) {
      const cents = parseAmountToCents(amountInput.value);
      if (cents && cents > fixedRent) {
        previewBox.textContent = `Fixed Rent: ${formatMoney(fixedRent, sym)} + Room Electricity: ${formatMoney(cents - fixedRent, sym)}`;
        previewBox.classList.remove("hidden");
      } else {
        previewBox.textContent = `Enter total bill above ${formatMoney(fixedRent, sym)} to calculate Room Electricity.`;
        previewBox.classList.remove("hidden");
      }
    } else {
      previewBox.classList.add("hidden");
    }
  }

  catSelect.addEventListener("change", () => {
    if (catSelect.value === "HOUSE_RENT" && canCombined) combinedCheckbox.checked = true;
    updateCombinedUI();
  });
  combinedCheckbox.addEventListener("change", updateCombinedUI);
  amountInput.addEventListener("input", updateCombinedUI);

  const saveBtn = el("button", {
    class: "btn btn-primary btn-full",
    text: "Save Expense",
    onClick: async () => {
      const cents = parseAmountToCents(amountInput.value);
      if (!cents) {
        showToast("Enter a valid positive amount.");
        return;
      }
      saveBtn.disabled = true;
      saveBtn.textContent = "Saving...";
      try {
        await saveExpenseWeb({
          title: titleInput.value || merchantInput.value || CATEGORIES.find((c) => c.id === catSelect.value)?.label || "Expense",
          merchant: merchantInput.value,
          category: catSelect.value,
          totalCents: cents,
          paidByMemberId: payerSelect.value,
          note: noteInput.value,
          splitRentAndElectricity: combinedMode,
          receiptBase64,
          lineItems: scannedLineItems,
          metadata: receiptMetadata
        });
        closeAddModal();
      } catch (err) {
        saveBtn.disabled = false;
        saveBtn.textContent = "Save Expense";
        showToast(err.message || "Could not save expense.");
      }
    }
  });

  return el("div", { class: "modal-backdrop", onClick: (e) => { if (e.target.classList.contains("modal-backdrop")) closeAddModal(); } }, [
    el("div", { class: "modal-card" }, [
      el("div", { class: "row-between" }, [
        el("h2", { class: "title-md", text: "Add Expense" }),
        el("button", { class: "btn btn-ghost", text: "Close", onClick: closeAddModal })
      ]),
      el("div", { class: "scanner-card" }, [
        el("div", { class: "row-between" }, [
          el("span", { class: "label-xs", text: "RECEIPT PHOTO & FAST OCR" }),
          el("span", { class: "muted", text: "Auto-fills form" })
        ]),
        el("div", { class: "row" }, [
          el("button", {
            class: "btn btn-primary",
            style: "flex:1",
            text: "Camera",
            onClick: openCameraCapture
          }),
          el("button", {
            class: "btn btn-outline",
            style: "flex:1",
            text: "Gallery",
            onClick: () => galleryFileInput.click()
          })
        ]),
        cameraFileInput,
        galleryFileInput,
        receiptStatusText,
        liveCameraWrap,
        receiptPreviewWrap,
        aiStatusContainer,
        metadataContainer,
        lineItemsContainer
      ]),
      el("div", { class: "field" }, [el("label", { text: "Category" }), catSelect]),
      combinedWrap,
      previewBox,
      el("div", { class: "field" }, [el("label", { text: "Title" }), titleInput]),
      el("div", { class: "field" }, [el("label", { text: "Merchant / Store (optional)" }), merchantInput]),
      el("div", { class: "field" }, [el("label", { text: `Amount (${sym})` }), amountInput]),
      el("div", { class: "field" }, [el("label", { text: "Paid By" }), payerSelect]),
      el("div", { class: "field" }, [el("label", { text: "Note (optional)" }), noteInput]),
      saveBtn
    ])
  ]);
}

function openEnlargedReceiptLightbox(imgSrc, title) {
  if (!imgSrc) return;
  const existing = document.getElementById("rl-receipt-lightbox");
  if (existing) existing.remove();

  let zoom = 1;
  const imgEl = el("img", {
    class: "receipt-lightbox-img",
    src: imgSrc,
    alt: title ? `Enlarged receipt for ${title}` : "Enlarged receipt photo"
  });
  const zoomLabel = el("button", {
    type: "button",
    class: "receipt-zoom-reset",
    title: "Reset zoom to 100%",
    text: "100%"
  });

  const applyZoom = (nextZoom) => {
    zoom = Math.max(1, Math.min(4, Math.round(nextZoom * 100) / 100));
    imgEl.style.transform = `scale(${zoom})`;
    imgEl.classList.toggle("is-zoomed", zoom > 1.01);
    zoomLabel.textContent = `${Math.round(zoom * 100)}%`;
  };

  imgEl.addEventListener("click", (e) => {
    e.stopPropagation();
    applyZoom(zoom > 1.05 ? 1 : 2);
  });
  zoomLabel.addEventListener("click", () => applyZoom(1));

  const close = () => {
    document.removeEventListener("keydown", onKeyDown);
    overlay.remove();
  };
  const onKeyDown = (e) => {
    if (e.key === "Escape") close();
  };
  document.addEventListener("keydown", onKeyDown);

  const stage = el("div", {
    class: "receipt-lightbox-stage",
    onClick: (e) => {
      if (e.target === stage) close();
    }
  }, [imgEl]);

  const overlay = el("div", { id: "rl-receipt-lightbox", class: "receipt-lightbox" }, [
    el("div", { class: "receipt-lightbox-topbar" }, [
      el("span", { class: "receipt-lightbox-title", text: title || "Receipt" }),
      el("button", {
        type: "button",
        class: "receipt-back-btn",
        text: "↙ Back to Normal",
        onClick: close
      })
    ]),
    stage,
    el("div", { class: "receipt-lightbox-bar" }, [
      el("div", { class: "receipt-zoom-pill" }, [
        el("button", {
          type: "button",
          class: "receipt-zoom-btn",
          title: "Zoom out",
          text: "−",
          onClick: () => applyZoom(zoom - 0.5)
        }),
        zoomLabel,
        el("button", {
          type: "button",
          class: "receipt-zoom-btn",
          title: "Zoom in",
          text: "+",
          onClick: () => applyZoom(zoom + 0.5)
        })
      ])
    ])
  ]);

  document.body.appendChild(overlay);
}

function renderReceiptModal() {
  const rm = state.receiptModal;
  if (!rm) return null;
  const close = () => {
    state.modal = null;
    state.receiptModal = null;
    render();
  };
  const imgSrc = rm.base64 ? `data:${rm.mimeType};base64,${rm.base64}` : null;
  return el("div", { class: "modal-backdrop", onClick: (e) => { if (e.target.classList.contains("modal-backdrop")) close(); } }, [
    el("div", { class: "modal-card" }, [
      el("div", { class: "row-between" }, [
        el("h2", { class: "title-md", text: rm.title || "Receipt Photo" }),
        el("button", { class: "btn btn-ghost", text: "Close", onClick: close })
      ]),
      rm.loading
        ? el("p", { class: "muted", text: "Loading receipt photo..." })
        : rm.error
          ? el("div", { class: "banner banner-error", text: rm.error })
          : el("div", {
              class: "receipt-click-box",
              title: "Click to enlarge receipt",
              onClick: () => openEnlargedReceiptLightbox(imgSrc, rm.title || "Receipt Photo")
            }, [
              el("img", {
                class: "receipt-full-img",
                src: imgSrc,
                alt: `Receipt for ${rm.title}`
              }),
              el("span", { class: "receipt-enlarge-hint", text: "⤢ Click to enlarge" })
            ])
    ])
  ]);
}

function renderConfirmModal() {
  const dlg = state.confirmDialog;
  if (!dlg) return null;
  const close = () => {
    state.modal = null;
    state.confirmDialog = null;
    render();
  };
  return el("div", { class: "modal-backdrop", onClick: (e) => { if (e.target.classList.contains("modal-backdrop")) close(); } }, [
    el("div", { class: "modal-card" }, [
      el("h2", { class: "title-md", text: dlg.title }),
      el("p", { class: "muted", text: dlg.body }),
      el("div", { class: "row", style: "justify-content:flex-end" }, [
        el("button", { class: "btn btn-outline", text: "Cancel", onClick: close }),
        el("button", {
          class: "btn btn-danger",
          text: dlg.confirmLabel || "Confirm",
          onClick: async () => {
            const fn = dlg.onConfirm;
            close();
            try {
              await fn();
            } catch (err) {
              showToast(err.message || "Action failed.");
            }
          }
        })
      ])
    ])
  ]);
}

function renderSettleModal() {
  const t = state.settleTarget;
  const sym = state.household?.currencySymbol || "$";
  if (!t) return null;
  const amtInput = el("input", { class: "input mono", value: (t.amountCents / 100).toFixed(2) });
  const noteInput = el("input", { class: "input", placeholder: "e.g., Zelle Conf #8492", value: "Zelle" });

  return el("div", { class: "modal-backdrop", onClick: (e) => { if (e.target.classList.contains("modal-backdrop")) { state.modal = null; render(); } } }, [
    el("div", { class: "modal-card" }, [
      el("div", { class: "row-between" }, [
        el("h2", { class: "title-md", text: "Mark Payment Received" }),
        el("button", { class: "btn btn-ghost", text: "Close", onClick: () => { state.modal = null; render(); } })
      ]),
      el("p", { class: "title-sm", text: `${t.fromName} pays ${t.toName}` }),
      el("div", { class: "field" }, [el("label", { text: `Amount (${sym})` }), amtInput]),
      el("div", { class: "field" }, [el("label", { text: "Method / Note" }), noteInput]),
      el("button", {
        class: "btn btn-primary btn-full",
        text: "Mark Paid",
        onClick: async () => {
          const cents = parseAmountToCents(amtInput.value);
          if (!cents) { showToast("Enter a valid amount."); return; }
          try {
            await recordSettlementWeb(t, cents, noteInput.value);
            state.modal = null;
            render();
          } catch (err) {
            showToast(err.message || "Could not record payment.");
          }
        }
      })
    ])
  ]);
}

function categoryMeta(catId) {
  return CATEGORIES.find((c) => c.id === catId) || CATEGORIES[CATEGORIES.length - 1];
}

function buildExpenseSubtitle(hh, exp) {
  const parts = [`Paid by ${memberName(hh, exp.paidByMemberId)}`];
  const merchant = (exp.merchant || "").trim();
  const title = (exp.title || "").trim();
  if (merchant && merchant.toLowerCase() !== title.toLowerCase()) {
    parts.push(merchant);
  }
  const note = (exp.note || "").trim();
  if (note && note.toLowerCase() !== merchant.toLowerCase()) {
    parts.push(note);
  }
  return parts.join(" · ");
}

async function openExpenseDetailWeb(exp, autoEnlargeReceipt = false) {
  state.expenseDetail = {
    expense: exp,
    receiptLoading: Boolean(exp.hasReceipt),
    receiptError: null,
    receiptBase64: null,
    receiptMimeType: "image/jpeg"
  };
  state.modal = "expense_detail";
  render();

  if (exp.hasReceipt && state.household) {
    try {
      const snap = await getDoc(doc(db, "households", state.household.id, "receipts", exp.id));
      if (!state.expenseDetail || state.expenseDetail.expense.id !== exp.id) return;
      if (snap.exists() && snap.data().imageBase64) {
        state.expenseDetail.receiptBase64 = snap.data().imageBase64;
        state.expenseDetail.receiptMimeType = snap.data().mimeType || "image/jpeg";
        state.expenseDetail.receiptLoading = false;
        render();
        if (autoEnlargeReceipt) {
          openEnlargedReceiptLightbox(
            `data:${state.expenseDetail.receiptMimeType};base64,${state.expenseDetail.receiptBase64}`,
            exp.title || "Receipt"
          );
        }
        return;
      } else {
        state.expenseDetail.receiptLoading = false;
        state.expenseDetail.receiptError = "Receipt photo not found.";
      }
    } catch (err) {
      if (!state.expenseDetail || state.expenseDetail.expense.id !== exp.id) return;
      state.expenseDetail.receiptLoading = false;
      state.expenseDetail.receiptError = err.message || "Could not load receipt photo.";
    }
    render();
  }
}

function renderExpenseDetailModal() {
  const detail = state.expenseDetail;
  const hh = state.household;
  if (!detail || !hh) return null;
  const exp = detail.expense;
  const sym = hh.currencySymbol || "$";
  const cat = categoryMeta(exp.category);
  const close = () => {
    state.modal = null;
    state.expenseDetail = null;
    render();
  };
  const metaBits = [
    exp.receiptDateLabel ? `Date: ${exp.receiptDateLabel}` : null,
    exp.receiptTimeLabel ? `Time: ${exp.receiptTimeLabel}` : null,
    exp.receiptLocationLabel ? `Location: ${exp.receiptLocationLabel}` : null
  ].filter(Boolean);

  const splitEntries = Object.entries(exp.splits || {});
  const lineItems = Array.isArray(exp.lineItems) ? exp.lineItems : [];
  const receiptSrc = detail.receiptBase64 ? `data:${detail.receiptMimeType};base64,${detail.receiptBase64}` : null;

  return el("div", { class: "modal-backdrop", onClick: (e) => { if (e.target.classList.contains("modal-backdrop")) close(); } }, [
    el("div", { class: "modal-card" }, [
      el("div", { class: "row-between" }, [
        el("div", { class: "row", style: "flex-wrap:wrap" }, [
          el("span", { class: `cat-pill ${cat.pillClass}`, text: cat.shortLabel }),
          exp.hasReceipt ? el("span", { class: "receipt-pill", text: "Receipt" }) : null
        ]),
        el("button", { class: "btn btn-ghost", text: "Close", onClick: close })
      ]),
      el("div", { class: "row-between", style: "align-items:flex-start" }, [
        el("div", { style: "min-width:0" }, [
          el("h2", { class: "title-lg", text: exp.title }),
          el("p", { class: "muted", text: buildExpenseSubtitle(hh, exp) })
        ]),
        el("span", { class: "mono title-lg", text: formatMoney(exp.totalCents, sym) })
      ]),
      metaBits.length > 0
        ? el("div", { class: "meta-strip" }, metaBits.map((line) => el("div", { class: "meta-line", text: line })))
        : null,
      exp.hasReceipt
        ? (detail.receiptLoading
            ? el("div", { class: "banner banner-info", text: "Loading receipt photo..." })
            : detail.receiptError
              ? el("div", { class: "banner banner-error", text: detail.receiptError })
              : receiptSrc
                ? el("div", {
                    class: "receipt-click-box",
                    title: "Click to enlarge receipt",
                    onClick: () => openEnlargedReceiptLightbox(receiptSrc, exp.title || "Receipt")
                  }, [
                    el("img", {
                      class: "receipt-full-img",
                      src: receiptSrc,
                      alt: `Receipt for ${exp.title}`
                    }),
                    el("span", { class: "receipt-enlarge-hint", text: "⤢ Click to enlarge" })
                  ])
                : null)
        : null,
      splitEntries.length > 0
        ? el("div", { class: "meta-strip" }, [
            el("span", { class: "label-xs", text: "SPLIT BREAKDOWN" }),
            ...splitEntries.map(([memberId, shareCents]) =>
              el("div", { class: "meta-line" }, [
                el("span", { text: memberName(hh, memberId) }),
                el("span", { class: "mono", text: formatMoney(shareCents, sym) })
              ])
            )
          ])
        : null,
      lineItems.length > 0
        ? el("div", { class: "meta-strip" }, [
            el("span", { class: "label-xs", text: `RECEIPT ITEMS (${lineItems.length})` }),
            ...lineItems.map((it) =>
              el("div", { class: "meta-line" }, [
                el("span", { text: it.name || "Item" }),
                el("span", { class: "mono", text: formatMoney(it.amountCents || 0, sym) })
              ])
            )
          ])
        : null,
      el("button", {
        class: "btn btn-danger-outline btn-full",
        text: "Delete Expense",
        onClick: async () => {
          await deleteExpenseWeb(exp);
          close();
        }
      })
    ])
  ]);
}

function renderDashboard() {
  const hh = state.household;
  const sym = hh.currencySymbol || "$";
  const summary = calculateMonthlySheet();
  const availMonths = computeAvailableMonthKeys();
  const monthIdx = availMonths.indexOf(state.selectedMonthKey);
  const myId = activeActorId();
  const myRow = summary.memberRows.find((r) => r.memberId === myId);
  const isHouseOwner = isHouseOwnerSession();
  const displayUserName = myRow?.name || state.userProfile?.displayName || state.firebaseUser?.displayName || "Member";

  const myPending = myRow?.thisMonthPendingCents || 0;
  const statusText = myPending < 0
    ? `You are owed ${formatMoney(-myPending, sym)}`
    : myPending > 0
      ? `You owe ${formatMoney(myPending, sym)}`
      : "You're all settled up";
  const statusDotColor = myPending < 0 ? "#4ade80" : myPending > 0 ? "#fb7185" : "#e5e7eb";

  const navItems = [
    { id: "sheet", label: "Sheet", icon: "📊" },
    { id: "history", label: "History", icon: "🧾" },
    { id: "bills", label: "Bills", icon: "🔁" },
    { id: "room", label: "Room", icon: "🏠" }
  ];

  const toggleTheme = () => {
    applyTheme(state.theme === "light" ? "dark" : "light");
    render();
  };

  const openAddExpense = () => {
    state.modal = "add_expense";
    render();
  };

  const incomingNudgesForMe = (state.paymentNudges || [])
    .filter((n) => !n.acknowledged && n.createdByUid !== myId && (n.toUid === myId || n.toMemberId === myId))
    .sort((a, b) => (b.createdAt?.seconds || 0) - (a.createdAt?.seconds || 0));

  const combinedAlerts = [
    ...state.liveExpenseAlerts.map((a) => ({
      key: `live_${a.id}`,
      payerName: a.payerName,
      title: a.title,
      totalFormatted: a.totalFormatted,
      onDismiss: () => dismissLiveExpenseAlert(a.id)
    })),
    ...incomingNudgesForMe
      .filter((n) => {
        // Avoid duplicating if the corresponding live expense alert is already visible
        const matchExpId = String(n.id || "").startsWith("exp_nudge_")
          ? String(n.id).replace(/^exp_nudge_/, "").split("_")[0]
          : null;
        return !matchExpId || !state.liveExpenseAlerts.some((a) => a.id.startsWith(matchExpId));
      })
      .slice(0, 2)
      .map((n) => {
        const sender = memberName(hh, n.fromMemberId);
        const amt = formatMoney(n.amountCents || 0, sym);
        // Extract clean expense title if formatted as "Payer added Title ($Amount)"
        let cleanTitle = n.message || "Expense";
        const addedIdx = cleanTitle.indexOf(" added ");
        if (addedIdx !== -1) {
          cleanTitle = cleanTitle.slice(addedIdx + 7).replace(/\s*\([^)]*\)\s*$/, "").trim() || cleanTitle;
        }
        return {
          key: `nudge_${n.id}`,
          payerName: sender,
          title: cleanTitle,
          totalFormatted: amt,
          onDismiss: () => acknowledgeNudgeWeb(n.id)
        };
      })
  ];

  const browserPerm = getBrowserNotificationPermission();

  const mainChildren = [
    // Mobile Compact Brand Bar (hidden on desktop where Sidebar is shown)
    el("div", { class: "mobile-top-bar" }, [
      el("div", { class: "row" }, [
        el("span", { class: "brand-badge", text: "RL" }),
        el("div", {}, [
          el("div", { class: "title-md", text: hh.name }),
          el("div", { class: "muted", text: `${displayUserName} · Code ${hh.inviteCode}` })
        ])
      ]),
      el("div", { class: "row" }, [
        browserPerm === "default"
          ? el("button", {
              type: "button",
              class: "btn btn-tonal btn-sm",
              text: "🔔 Enable Alerts",
              onClick: requestBrowserNotificationPermission
            })
          : null,
        el("button", {
          class: "theme-circle-btn",
          title: state.theme === "dark" ? "Switch to Light Mode" : "Switch to Dark Mode",
          text: state.theme === "dark" ? "☀" : "🌙",
          onClick: toggleTheme
        })
      ])
    ]),
    // Live Firebase Expense Notification Popups (Payer name, expense title, and total amount only)
    combinedAlerts.length > 0
      ? el(
          "div",
          { class: "firebase-expense-alert-stack" },
          combinedAlerts.map((alert) =>
            el("div", { class: "firebase-expense-alert", role: "status" }, [
              el("div", { class: "firebase-expense-alert-main" }, [
                el("div", { class: "firebase-expense-alert-badge" }, [
                  el("span", { class: "firebase-expense-alert-dot" }),
                  el("span", { text: `NEW EXPENSE · ${alert.payerName}` })
                ]),
                el("div", {
                  class: "firebase-expense-alert-title",
                  text: `${alert.payerName} added ${alert.title}`
                })
              ]),
              el("div", { class: "firebase-expense-alert-actions" }, [
                el("span", {
                  class: "firebase-expense-alert-amount mono",
                  text: alert.totalFormatted
                }),
                el("button", {
                  type: "button",
                  class: "firebase-expense-alert-close",
                  title: "Dismiss notification",
                  text: "✕",
                  onClick: alert.onDismiss
                })
              ])
            ])
          )
        )
      : null
  ];

  if (state.activeTab === "sheet") {
    mainChildren.push(
      // Month Switcher
      el("div", { class: "month-bar", style: "margin-bottom:16px" }, [
        el("button", {
          class: "btn btn-ghost",
          text: "‹",
          disabled: monthIdx <= 0,
          onClick: () => { if (monthIdx > 0) { state.selectedMonthKey = availMonths[monthIdx - 1]; render(); } }
        }),
        el("strong", { text: summary.monthLabel }),
        el("button", {
          class: "btn btn-ghost",
          text: "›",
          disabled: monthIdx < 0 || monthIdx >= availMonths.length - 1,
          onClick: () => { if (monthIdx < availMonths.length - 1) { state.selectedMonthKey = availMonths[monthIdx + 1]; render(); } }
        })
      ]),

      // Hero Card
      el("div", { class: "hero-card", style: "margin-bottom:16px" }, [
        el("div", { class: "row-between" }, [
          el("span", { class: "label-xs", text: "YOUR MONTHLY SPENDING", style: "color:#cbd2dc" }),
          el("span", { class: "hero-pill", text: isHouseOwner ? `Owner · ${myRow?.name || "You"}` : (myRow?.name || "Roommate") })
        ]),
        el("div", { class: "hero-amount mono", text: formatMoney(myRow?.spentCents || 0, sym) }),
        el("div", { class: "hero-pill", style: `color:${statusDotColor}` }, [
          el("span", { style: `width:7px;height:7px;border-radius:999px;background:${statusDotColor};display:inline-block` }),
          el("span", { text: statusText })
        ]),
        el("div", { class: "hero-strip" }, [
          el("div", {}, [
            el("div", { class: "hero-strip-label", text: "Total Spend" }),
            el("div", { class: "hero-strip-val mono", text: formatMoney(summary.totalCents, sym) })
          ]),
          el("div", {}, [
            el("div", { class: "hero-strip-label", text: "Per Person" }),
            el("div", { class: "hero-strip-val mono", text: formatMoney(summary.perPersonCents, sym) })
          ]),
          el("div", {}, [
            el("div", { class: "hero-strip-label", text: "Entries" }),
            el("div", { class: "hero-strip-val mono", text: String(summary.monthExpenses.length) })
          ])
        ])
      ]),

      // Per-Person Balance Cards
      el("div", { class: "balance-grid", style: "margin-bottom:16px" }, summary.memberRows.map((row) => {
        const cls = row.thisMonthPendingCents < 0 ? "status-owed" : row.thisMonthPendingCents > 0 ? "status-owes" : "status-clear";
        const lbl = row.thisMonthPendingCents < 0
          ? `Owed ${formatMoney(-row.thisMonthPendingCents, sym)}`
          : row.thisMonthPendingCents > 0
            ? `Owes ${formatMoney(row.thisMonthPendingCents, sym)}`
            : "Clear";
        return el("div", { class: "card col", style: "padding:14px" }, [
          el("div", { class: "row" }, [
            el("span", { class: "avatar", text: (row.name[0] || "R").toUpperCase() }),
            el("div", {}, [
              el("div", { class: "title-sm", text: row.name }),
              row.memberId === myId ? el("div", { class: "label-xs", text: "You" }) : null
            ])
          ]),
          el("div", {}, [
            el("div", { class: "muted", text: "Spent this month" }),
            el("div", { class: "title-md mono", text: formatMoney(row.spentCents, sym) })
          ]),
          el("span", { class: `status-pill ${cls}`, text: lbl })
        ]);
      })),

      // Balance Sheet Table
      el("div", { class: "card col", style: "margin-bottom:16px" }, [
        el("h2", { class: "title-md", text: "Roommate Balance Sheet" }),
        el("p", { class: "muted", text: "- owed to you · + you owe" }),
        el("table", { class: "ledger-table" }, [
          el("thead", {}, el("tr", {}, [
            el("th", { text: "Member" }),
            el("th", { text: "Spending" }),
            el("th", { text: "Last Mo." }),
            el("th", { text: "Pending" })
          ])),
          el("tbody", {}, [
            ...summary.memberRows.map((row) => el("tr", {}, [
              el("td", { text: row.memberId === myId ? `${row.name} (You)` : row.name }),
              el("td", { class: "mono", text: formatMoney(row.spentCents, sym) }),
              el("td", { class: "mono muted", text: formatMoney(row.lastMonthBalanceCents, sym) }),
              el("td", {
                class: "mono",
                style: `font-weight:700;color:${row.thisMonthPendingCents < 0 ? "var(--positive)" : row.thisMonthPendingCents > 0 ? "var(--negative)" : "var(--text-muted)"}`,
                text: formatMoney(row.thisMonthPendingCents, sym)
              })
            ])),
            el("tr", { style: "font-weight:700" }, [
              el("td", { text: "Total" }),
              el("td", { class: "mono", text: formatMoney(summary.totalCents, sym) }),
              el("td", { class: "mono", text: formatMoney(summary.totalLastMonthCents, sym) }),
              el("td", { class: "mono", text: formatMoney(summary.totalPendingCents, sym) })
            ])
          ])
        ])
      ]),

      // Zelle Settlements
      el("div", { class: "card col" }, [
        el("div", { class: "row-between" }, [
          el("h2", { class: "title-md", text: "Zelle & Debt Settlement" }),
          el("span", {
            class: `status-pill ${summary.transfers.length === 0 ? "status-clear" : "status-owes"}`,
            text: summary.transfers.length === 0 ? "All Clear" : `${summary.transfers.length} Pending`
          })
        ]),
        summary.transfers.length === 0
          ? el("div", { class: "banner banner-info", text: "Everyone is clear! No pending Zelle transfers for this month." })
          : el("div", { class: "col" }, summary.transfers.map((t) =>
              el("div", { class: "expense-row" }, [
                el("div", {}, [
                  el("div", { class: "title-sm", text: `${t.fromName} → ${t.toName}` }),
                  el("div", { class: "mono", style: "color:var(--negative);font-weight:700", text: formatMoney(t.amountCents, sym) })
                ]),
                el("button", {
                  class: "btn btn-tonal",
                  text: "Mark Paid (Zelle)",
                  onClick: () => { state.settleTarget = t; state.modal = "settle"; render(); }
                })
              ])
            ))
      ])
    );
  } else if (state.activeTab === "history") {
    const q = (state.historySearch || "").trim().toLowerCase();
    const filteredExpenses = summary.monthExpenses.filter((exp) => {
      const catOk = state.historyCategory === "ALL" || exp.category === state.historyCategory;
      const queryOk = !q ||
        (exp.title || "").toLowerCase().includes(q) ||
        (exp.merchant || "").toLowerCase().includes(q) ||
        (exp.note || "").toLowerCase().includes(q) ||
        (exp.receiptLocationLabel || "").toLowerCase().includes(q) ||
        memberName(hh, exp.paidByMemberId).toLowerCase().includes(q);
      return catOk && queryOk;
    });

    const searchInput = el("input", {
      class: "history-search-input",
      type: "search",
      placeholder: "Search expenses by title, merchant, or note...",
      value: state.historySearch
    });
    const listContainer = el("div", { class: "expense-card-list" });
    const countHeading = el("h2", { class: "title-md", text: `Expenses (${filteredExpenses.length})` });

    const renderFilteredList = () => {
      const term = (state.historySearch || "").trim().toLowerCase();
      const rows = summary.monthExpenses.filter((exp) => {
        const catOk = state.historyCategory === "ALL" || exp.category === state.historyCategory;
        const queryOk = !term ||
          (exp.title || "").toLowerCase().includes(term) ||
          (exp.merchant || "").toLowerCase().includes(term) ||
          (exp.note || "").toLowerCase().includes(term) ||
          (exp.receiptLocationLabel || "").toLowerCase().includes(term) ||
          memberName(hh, exp.paidByMemberId).toLowerCase().includes(term);
        return catOk && queryOk;
      });
      countHeading.textContent = `Expenses (${rows.length})`;
      listContainer.replaceChildren();
      if (rows.length === 0) {
        listContainer.appendChild(
          el("p", {
            class: "muted",
            style: "padding:16px 4px",
            text: term || state.historyCategory !== "ALL"
              ? "No matching expenses found."
              : `No expenses logged for ${summary.monthLabel} yet.`
          })
        );
        return;
      }
      for (const exp of rows) {
        const cat = categoryMeta(exp.category);
        listContainer.appendChild(
          el("button", {
            type: "button",
            class: "expense-card",
            onClick: () => openExpenseDetailWeb(exp)
          }, [
            el("div", { class: "expense-card-main" }, [
              el("div", { class: "expense-card-top" }, [
                el("span", { class: `cat-pill ${cat.pillClass}`, text: cat.shortLabel }),
                el("span", { class: "expense-card-title", text: exp.title }),
                exp.hasReceipt
                  ? el("span", {
                      class: "receipt-pill clickable-pill",
                      title: "View enlarged receipt",
                      text: "Receipt",
                      onClick: (e) => {
                        e.stopPropagation();
                        openExpenseDetailWeb(exp, true);
                      }
                    })
                  : null
              ]),
              el("div", { class: "expense-card-sub", text: buildExpenseSubtitle(hh, exp) })
            ]),
            el("span", { class: "expense-card-amount mono", text: formatMoney(exp.totalCents, sym) })
          ])
        );
      }
    };

    searchInput.addEventListener("input", (e) => {
      state.historySearch = e.target.value;
      renderFilteredList();
    });
    renderFilteredList();

    mainChildren.push(
      // Top Search & Category Filter Card
      el("div", { class: "card col", style: "margin-bottom:16px;gap:14px" }, [
        searchInput,
        el("div", { class: "filter-pill-row" }, [
          el("button", {
            type: "button",
            class: `filter-pill ${state.historyCategory === "ALL" ? "active" : ""}`,
            text: "All",
            onClick: () => { state.historyCategory = "ALL"; render(); }
          }),
          ...CATEGORIES.map((cat) =>
            el("button", {
              type: "button",
              class: `filter-pill ${state.historyCategory === cat.id ? "active" : ""}`,
              text: cat.shortLabel,
              onClick: () => {
                state.historyCategory = state.historyCategory === cat.id ? "ALL" : cat.id;
                render();
              }
            })
          )
        ])
      ]),
      // Main Expenses Container Card
      el("div", { class: "card col", style: "gap:14px" }, [
        el("div", { class: "row-between" }, [
          countHeading,
          el("span", { class: "muted", text: summary.monthLabel })
        ]),
        listContainer
      ])
    );
  } else if (state.activeTab === "bills") {
    mainChildren.push(
      el("div", { class: "card col" }, [
        el("h2", { class: "title-md", text: "Fixed Monthly Bills" }),
        el("p", { class: "muted", text: "Synced in real time with your Android RoomLedger app." }),
        state.recurringBills.length === 0
          ? el("p", { class: "muted", text: "No fixed monthly bills configured yet." })
          : el("div", { class: "expense-card-list" }, state.recurringBills.map((bill) => {
              const cat = categoryMeta(bill.category);
              return el("div", { class: "expense-card", style: "cursor:default" }, [
                el("div", { class: "expense-card-main" }, [
                  el("div", { class: "expense-card-top" }, [
                    el("span", { class: `cat-pill ${cat.pillClass}`, text: cat.shortLabel }),
                    el("span", { class: "expense-card-title", text: bill.title })
                  ]),
                  el("div", { class: "expense-card-sub", text: `Day ${bill.dueDayOfMonth || 1} · Paid by ${memberName(hh, bill.paidByMemberId)}` })
                ]),
                el("span", { class: "expense-card-amount mono", text: formatMoney(bill.amountCents, sym) })
              ]);
            }))
      ])
    );
  } else if (state.activeTab === "room") {
    const shareUrl = `${CANONICAL_WEB_APP_URL}/?code=${hh.inviteCode}`;
    const members = memberList(hh);
    mainChildren.push(
      el("div", { class: "card row-between", style: "margin-bottom:14px" }, [
        el("div", {}, [
          el("div", { class: "title-sm", text: "Theme" }),
          el("div", { class: "muted", text: state.theme === "light" ? "Currently Light Mode" : "Currently Dark Mode" })
        ]),
        el("button", {
          class: "btn btn-tonal",
          text: state.theme === "light" ? "Dark Mode" : "Light Mode",
          onClick: toggleTheme
        })
      ]),
      (() => {
        const spacedCode = String(hh.inviteCode || "").trim().toUpperCase().split("").join(" ");

        const copyToClipboard = async (text) => {
          try {
            await navigator.clipboard.writeText(text);
            return true;
          } catch {
            return false;
          }
        };

        const codeCopyBtn = el("button", {
          type: "button",
          class: "invite-code-copy-btn",
          title: "Copy homeowner code",
          "aria-label": "Copy homeowner code",
          text: "⧉"
        });
        codeCopyBtn.addEventListener("click", async () => {
          await copyToClipboard(hh.inviteCode);
          codeCopyBtn.classList.add("copied");
          codeCopyBtn.textContent = "✓";
          showToast("Homeowner code copied!");
          setTimeout(() => {
            codeCopyBtn.classList.remove("copied");
            codeCopyBtn.textContent = "⧉";
          }, 2000);
        });

        const copyLinkBtn = el("button", {
          type: "button",
          class: "invite-footer-btn",
          text: "🔗 Copy Link"
        });

        const markLinkCopied = () => {
          copyLinkBtn.classList.add("copied");
          copyLinkBtn.textContent = "✓ Copied!";
          setTimeout(() => {
            copyLinkBtn.classList.remove("copied");
            copyLinkBtn.textContent = "🔗 Copy Link";
          }, 2000);
        };

        const openQrPopup = () => {
          const existing = document.getElementById("rl-qr-popup");
          if (existing) existing.remove();

          const canvas = document.createElement("canvas");
          try {
            renderQrToCanvas(canvas, shareUrl, 240);
          } catch {
            // fallback handled gracefully
          }

          const closeQr = () => {
            document.removeEventListener("keydown", onEsc);
            backdrop.remove();
          };
          const onEsc = (e) => {
            if (e.key === "Escape") closeQr();
          };
          document.addEventListener("keydown", onEsc);

          const backdrop = el("div", {
            id: "rl-qr-popup",
            class: "modal-backdrop",
            onClick: (e) => { if (e.target === backdrop) closeQr(); }
          }, [
            el("div", { class: "modal-card", style: "max-width:360px;text-align:center;align-items:center" }, [
              el("h2", { class: "title-lg", text: `Join ${hh.name}` }),
              el("div", { class: "qr-canvas-frame" }, [canvas]),
              el("p", {
                class: "muted",
                text: "Scan to join on iPhone, Android, or Web. App link copied to clipboard."
              }),
              el("button", {
                type: "button",
                class: "btn btn-primary btn-full",
                text: "Close",
                onClick: closeQr
              })
            ])
          ]);
          document.body.appendChild(backdrop);
        };

        copyLinkBtn.addEventListener("click", async () => {
          await copyToClipboard(shareUrl);
          markLinkCopied();
          showToast("App invite link copied!");
        });

        const qrBtn = el("button", {
          type: "button",
          class: "invite-footer-btn",
          text: "⊞ QR Code",
          onClick: async () => {
            await copyToClipboard(shareUrl);
            markLinkCopied();
            showToast("App invite link copied!");
            openQrPopup();
          }
        });

        const shareInviteBtn = el("button", {
          type: "button",
          class: "invite-share-cta",
          text: "↪ Share Invite",
          onClick: async () => {
            await copyToClipboard(shareUrl);
            markLinkCopied();
            if (navigator.share) {
              try {
                await navigator.share({
                  title: `Join ${hh.name} on RoomLedger`,
                  text: `Join our RoomLedger household "${hh.name}". Sign in with Google (Gmail) or Email and enter code ${hh.inviteCode}:`,
                  url: shareUrl
                });
                return;
              } catch {
                // User cancelled or share unavailable; link already copied
              }
            }
            showToast("App invite link copied!");
          }
        });

        return el("div", { class: "invite-card" }, [
          el("div", { class: "invite-card-body" }, [
            el("div", { class: "invite-header" }, [
              el("div", {}, [
                el("div", { class: "label-xs", text: "INVITE ROOMMATES" }),
                el("div", { class: "title-lg", style: "margin-top:2px", text: hh.name })
              ]),
              el("span", { class: "invite-verified-pill", text: "Verified Join" })
            ]),
            el("div", { class: "invite-code-pill" }, [
              el("span", { class: "invite-code-text mono", text: spacedCode }),
              codeCopyBtn
            ]),
            shareInviteBtn
          ]),
          el("div", { class: "invite-footer" }, [
            qrBtn,
            el("div", { class: "invite-footer-divider" }),
            copyLinkBtn
          ])
        ]);
      })(),
      el("div", { class: "card col", style: "margin-bottom:14px" }, [
        el("div", { class: "row-between" }, [
          el("h2", { class: "title-md", text: `Roommates (${members.length})` }),
          isHouseOwner ? el("span", { class: "label-xs", text: "OWNER CONTROLS" }) : null
        ]),
        el("div", {}, members.map((m) => {
          const isOwnerRow = m.memberId === hh.createdByUid;
          const isMe = m.memberId === myId;
          return el("div", { class: "expense-row" }, [
            el("div", { class: "row" }, [
              el("span", { class: "avatar", text: (m.name[0] || "R").toUpperCase() }),
              el("div", {}, [
                el("div", { class: "title-sm", text: m.name }),
                el("div", {
                  class: "muted",
                  text: isOwnerRow
                    ? (isMe ? "Homeowner (You)" : "Homeowner")
                    : (isMe ? "Roommate (You)" : "Roommate")
                })
              ])
            ]),
            isHouseOwner && !isOwnerRow
              ? el("button", {
                  class: "btn btn-danger-outline btn-sm",
                  text: "Kick",
                  onClick: () => {
                    state.confirmDialog = {
                      title: `Kick ${m.name} permanently?`,
                      body: `This permanently removes ${m.name} from ${hh.name} and ends their active session. Past expenses stay in history.`,
                      confirmLabel: "Kick Permanently",
                      onConfirm: () => kickRoommateWeb(m)
                    };
                    state.modal = "confirm";
                    render();
                  }
                })
              : null
          ]);
        }))
      ]),
      el("div", { class: "card col", style: "margin-bottom:14px" }, [
        (() => {
          const userNotifsEnabled = state.userProfile?.notificationsEnabled !== false;
          const perm = getBrowserNotificationPermission();
          const statusLabel = !userNotifsEnabled
            ? "Muted"
            : perm === "granted"
              ? "Browser & Firebase Live"
              : "Firebase Live";
          const statusCls = !userNotifsEnabled ? "status-clear" : "status-owed";
          return el("div", { class: "col" }, [
            el("div", { class: "row-between" }, [
              el("span", { class: "label-xs", text: "FIREBASE EXPENSE NOTIFICATIONS" }),
              el("span", { class: `status-pill ${statusCls}`, text: statusLabel })
            ]),
            el("p", {
              class: "muted",
              text: "Automatically pops notifications with payer name, expense title, and total amount on Web and installed Android phones via Firebase."
            }),
            el("div", { class: "row", style: "flex-wrap:wrap" }, [
              perm === "default"
                ? el("button", {
                    type: "button",
                    class: "btn btn-primary btn-sm",
                    text: "Enable Browser Alerts",
                    onClick: requestBrowserNotificationPermission
                  })
                : null,
              el("button", {
                type: "button",
                class: "btn btn-tonal btn-sm",
                text: userNotifsEnabled ? "Mute Notifications" : "Turn On Notifications",
                onClick: async () => {
                  if (!state.firebaseUser) return;
                  const nextVal = !userNotifsEnabled;
                  try {
                    await updateDoc(doc(db, "users", state.firebaseUser.uid), {
                      notificationsEnabled: nextVal,
                      updatedAt: serverTimestamp()
                    });
                    showToast(nextVal ? "Firebase expense notifications enabled!" : "Notifications muted.");
                  } catch (err) {
                    showToast(err.message || "Could not update notification preference.");
                  }
                }
              }),
              el("button", {
                type: "button",
                class: "btn btn-outline btn-sm",
                text: "Preview Popup",
                onClick: () => {
                  triggerIncomingExpenseNotification({
                    id: `preview_${Date.now()}`,
                    payerName: displayUserName,
                    title: "Grocery Shopping",
                    totalFormatted: formatMoney(2200, sym)
                  });
                }
              })
            ])
          ]);
        })()
      ]),
      el("div", { class: "card col", style: "margin-bottom:14px" }, [
        (() => {
          const upd = state.appUpdateConfig;
          const hasNew = upd && Number(upd.latestVersionCode || 0) > WEB_APP_VERSION_CODE;
          return el("div", { class: "col" }, [
            el("div", { class: "row-between" }, [
              el("span", { class: "label-xs", text: "APP UPDATES" }),
              el("span", {
                class: `status-pill ${hasNew ? "status-owed" : "status-clear"}`,
                text: hasNew ? `v${upd.latestVersionName} Ready` : `v${WEB_APP_VERSION_NAME} · Up to date`
              })
            ]),
            el("p", {
              class: "muted",
              text: hasNew
                ? `Update popup active for v${upd.latestVersionName} (Build ${upd.latestVersionCode}).`
                : `Current version v${WEB_APP_VERSION_NAME} (Build ${WEB_APP_VERSION_CODE}).`
            }),
            el("div", { class: "row", style: "flex-wrap:wrap" }, [
              el("button", {
                type: "button",
                class: "btn btn-outline btn-sm",
                text: hasNew ? "Open Update Popup" : "Check Updates",
                onClick: () => {
                  if (hasNew) {
                    state.dismissedUpdateCode = null;
                    state.forceShowUpdatePopup = true;
                    render();
                  } else {
                    showToast(`You're on the latest version (v${WEB_APP_VERSION_NAME}).`);
                  }
                }
              }),
              isHouseOwner
                ? el("button", {
                    type: "button",
                    class: "btn btn-tonal btn-sm",
                    text: "Push Update Popup",
                    onClick: () => {
                      state.modal = "publish_update";
                      render();
                    }
                  })
                : null
            ])
          ]);
        })()
      ]),
      el("div", { class: "card col" }, [
        (() => {
          const providerInfo = getAuthProviderInfo(state.firebaseUser);
          return el("div", { class: "row-between" }, [
            el("span", { class: "label-xs", text: "ACCOUNT & SECURITY" }),
            el("span", { class: "status-pill status-owed", text: providerInfo.label })
          ]);
        })(),
        el("div", {
          class: "title-sm",
          text: `${isHouseOwner ? "Homeowner" : "Roommate"} · ${state.firebaseUser?.email || myRow?.name || ""}`
        }),
        getAuthProviderInfo(state.firebaseUser).hasPassword && state.firebaseUser?.email
          ? el("button", {
              class: "btn btn-tonal btn-full",
              text: "Send Password Reset Email",
              onClick: async () => {
                try {
                  await sendPasswordResetEmail(auth, state.firebaseUser.email);
                } catch {
                  // Ignore enumeration errors
                }
                showToast(`Password reset link sent to ${state.firebaseUser.email}`);
              }
            })
          : null,
        el("button", {
          class: "btn btn-outline btn-full",
          text: "Sign Out",
          onClick: exitSession
        }),
        el("button", {
          class: "btn btn-danger-outline btn-full",
          text: isHouseOwner ? "Delete House Permanently" : "Leave House Permanently",
          onClick: () => {
            state.confirmDialog = {
              title: isHouseOwner ? `Delete ${hh.name} permanently?` : `Leave ${hh.name} permanently?`,
              body: isHouseOwner
                ? `This permanently deletes ${hh.name} and deactivates Homeowner Code ${hh.inviteCode} for all roommates.`
                : `This permanently removes your roommate profile from ${hh.name}. You will need the Homeowner Code to rejoin later.`,
              confirmLabel: isHouseOwner ? "Delete Permanently" : "Leave Permanently",
              onConfirm: () => leaveOrDeleteHousePermanentlyWeb()
            };
            state.modal = "confirm";
            render();
          }
        })
      ])
    );
  }

  return el("div", { class: "workspace-layout" }, [
    // Desktop Left Sidebar
    el("aside", { class: "sidebar" }, [
      el("div", { class: "sidebar-brand-row" }, [
        el("div", { class: "sidebar-brand-left" }, [
          el("span", { class: "brand-badge", text: "RL" }),
          el("div", { class: "sidebar-brand-text" }, [
            el("span", { class: "sidebar-brand-name", text: "RoomLedger" }),
            el("span", { class: "sidebar-brand-user", text: displayUserName })
          ])
        ]),
        el("button", {
          type: "button",
          class: "theme-circle-btn",
          title: state.theme === "dark" ? "Switch to Light Mode" : "Switch to Dark Mode",
          text: state.theme === "dark" ? "☀" : "🌙",
          onClick: toggleTheme
        })
      ]),
      el("nav", { class: "sidebar-nav" }, navItems.map((item) =>
        el("button", {
          type: "button",
          class: `sidebar-item ${state.activeTab === item.id ? "active" : ""}`,
          onClick: () => { state.activeTab = item.id; render(); }
        }, [
          el("span", { text: item.icon }),
          el("span", { text: item.label })
        ])
      )),
      el("div", { class: "sidebar-footer" }, [
        el("button", {
          type: "button",
          class: "btn btn-primary btn-full",
          text: "+ Add Expense",
          onClick: openAddExpense
        }),
        el("button", {
          type: "button",
          class: "btn btn-outline btn-full",
          text: "Sign Out",
          onClick: exitSession
        })
      ])
    ]),
    // Main Content Area
    el("main", { class: "app-main" }, [
      el("div", { class: "app-shell" }, mainChildren)
    ]),
    // Mobile Bottom Nav
    el("nav", { class: "bottom-nav" }, [
      el("div", { class: "bottom-nav-inner" }, navItems.map((item) =>
        el("button", {
          type: "button",
          class: `nav-btn ${state.activeTab === item.id ? "active" : ""}`,
          text: item.label,
          onClick: () => { state.activeTab = item.id; render(); }
        })
      ))
    ]),
    // Floating Bottom-Right Pill FAB
    (state.activeTab === "sheet" || state.activeTab === "history")
      ? el("button", {
          type: "button",
          class: "fab-add-expense",
          text: "+ Add Expense",
          onClick: openAddExpense
        })
      : null,
    state.modal === "add_expense" ? renderAddExpenseModal() : null,
    state.modal === "settle" ? renderSettleModal() : null,
    state.modal === "receipt" ? renderReceiptModal() : null,
    state.modal === "expense_detail" ? renderExpenseDetailModal() : null,
    state.modal === "confirm" ? renderConfirmModal() : null,
    state.modal === "publish_update" ? renderPublishUpdateModal() : null,
    renderAppUpdateModalIfNeeded()
  ]);
}

function renderAppUpdateModalIfNeeded() {
  const upd = state.appUpdateConfig;
  if (!upd) return null;
  const latestCode = Number(upd.latestVersionCode || 0);
  const minCode = Number(upd.minRequiredVersionCode || 0);
  const hasNewer = latestCode > WEB_APP_VERSION_CODE;
  const isMandatory = WEB_APP_VERSION_CODE < minCode;
  const shouldShow =
    state.forceShowUpdatePopup ||
    (hasNewer && (isMandatory || state.dismissedUpdateCode !== latestCode));
  if (!shouldShow) return null;

  const dismissLater = () => {
    if (isMandatory) return;
    state.forceShowUpdatePopup = false;
    state.dismissedUpdateCode = latestCode;
    render();
  };

  return el(
    "div",
    {
      class: "modal-backdrop",
      onClick: (e) => {
        if (!isMandatory && e.target.classList.contains("modal-backdrop")) dismissLater();
      }
    },
    [
      el("div", { class: "modal-card", style: "max-width:420px;text-align:center" }, [
        el("div", { style: "display:flex;justify-content:center" }, [
          el("span", {
            class: `status-pill ${isMandatory ? "status-owes" : "status-owed"}`,
            text: isMandatory ? "REQUIRED UPDATE" : "UPDATE AVAILABLE"
          })
        ]),
        el("h2", { class: "title-lg", text: `RoomLedger v${upd.latestVersionName || latestCode}` }),
        el("p", {
          class: "muted",
          text: isMandatory
            ? "Please update RoomLedger to continue using your shared household ledger."
            : "A newer version of RoomLedger is ready with the latest fixes and features."
        }),
        el("div", { class: "meta-strip", style: "text-align:left" }, [
          el("div", { class: "meta-line" }, [
            el("span", { class: "muted", text: "Version" }),
            el("span", { class: "mono", text: `v${WEB_APP_VERSION_NAME} → v${upd.latestVersionName || latestCode}` })
          ]),
          upd.releaseNotes
            ? el("div", { style: "margin-top:6px;white-space:pre-line;font-size:13px", text: upd.releaseNotes })
            : null
        ]),
        el("button", {
          type: "button",
          class: "btn btn-primary btn-full",
          text: "Update Now",
          onClick: () => {
            state.forceShowUpdatePopup = false;
            const url = String(upd.updateUrl || "").trim();
            if (url.startsWith("https://")) {
              window.open(url, "_blank", "noopener,noreferrer");
            }
            window.location.reload();
          }
        }),
        !isMandatory
          ? el("button", {
              type: "button",
              class: "btn btn-ghost btn-full",
              text: "Maybe Later",
              onClick: dismissLater
            })
          : null
      ])
    ]
  );
}

function renderPublishUpdateModal() {
  const hh = state.household;
  if (!hh) return null;
  const existing = state.appUpdateConfig;
  const nextCode = Math.max(WEB_APP_VERSION_CODE + 1, Number(existing?.latestVersionCode || WEB_APP_VERSION_CODE + 1));

  const nameInput = el("input", {
    class: "input",
    value: existing?.latestVersionName || `${nextCode}.0`,
    placeholder: "e.g., 4.0"
  });
  const codeInput = el("input", {
    class: "input",
    type: "number",
    value: String(nextCode),
    min: "1",
    max: "9999"
  });
  const urlInput = el("input", {
    class: "input",
    value: existing?.updateUrl || CANONICAL_WEB_APP_URL,
    placeholder: "https://..."
  });
  const notesInput = el("textarea", {
    class: "input",
    rows: "3",
    placeholder: "What's new in this update?"
  });
  notesInput.value =
    existing?.releaseNotes ||
    "• Instant Firebase expense notifications\n• Compact Invite Roommates card with QR code";
  const forceCheck = el("input", {
    type: "checkbox",
    checked: Number(existing?.minRequiredVersionCode || 0) > WEB_APP_VERSION_CODE
  });
  const errBox = el("div", { class: "banner banner-error hidden" });

  const close = () => {
    state.modal = null;
    render();
  };

  return el(
    "div",
    {
      class: "modal-backdrop",
      onClick: (e) => {
        if (e.target.classList.contains("modal-backdrop")) close();
      }
    },
    [
      el("div", { class: "modal-card" }, [
        el("div", { class: "row-between" }, [
          el("h2", { class: "title-lg", text: "Push Update Popup" }),
          el("button", { class: "btn btn-ghost", text: "Close", onClick: close })
        ]),
        el("p", {
          class: "muted",
          text: `Publishes a Firebase update popup to all roommates on older builds (current Build ${WEB_APP_VERSION_CODE}).`
        }),
        el("div", { class: "row", style: "gap:10px" }, [
          el("div", { class: "field", style: "flex:1" }, [el("label", { text: "Version Name" }), nameInput]),
          el("div", { class: "field", style: "flex:1" }, [el("label", { text: "Build #" }), codeInput])
        ]),
        el("div", { class: "field" }, [el("label", { text: "Update / Download Link (https://)" }), urlInput]),
        el("div", { class: "field" }, [el("label", { text: "What's New" }), notesInput]),
        el("label", { class: "row", style: "cursor:pointer;font-size:13px" }, [
          forceCheck,
          el("span", { text: "Require update (hide \"Maybe Later\")" })
        ]),
        errBox,
        el("button", {
          type: "button",
          class: "btn btn-primary btn-full",
          text: "Publish Update Popup",
          onClick: async () => {
            errBox.classList.add("hidden");
            const code = parseInt(codeInput.value, 10);
            const vName = nameInput.value.trim().slice(0, 30);
            const url = urlInput.value.trim().slice(0, 500);
            const notes = notesInput.value.trim().slice(0, 600);
            if (!Number.isInteger(code) || code < 1 || code > 9999) {
              errBox.textContent = "Enter a valid build number (1–9999).";
              errBox.classList.remove("hidden");
              return;
            }
            if (!vName) {
              errBox.textContent = "Enter a version name (e.g., 4.0).";
              errBox.classList.remove("hidden");
              return;
            }
            if (!/^https:\/\/.+/.test(url)) {
              errBox.textContent = "Update link must start with https://";
              errBox.classList.remove("hidden");
              return;
            }
            try {
              await setDoc(doc(db, "households", hh.id, "appUpdates", "latest"), {
                latestVersionCode: code,
                latestVersionName: vName,
                minRequiredVersionCode: forceCheck.checked ? code : 0,
                releaseNotes: notes,
                updateUrl: url,
                updatedByUid: activeActorId(),
                updatedAt: serverTimestamp()
              });
              showToast(`Update popup published for v${vName}!`);
              close();
            } catch (err) {
              errBox.textContent = err.message || "Failed to publish update popup.";
              errBox.classList.remove("hidden");
            }
          }
        }),
        existing
          ? el("button", {
              type: "button",
              class: "btn btn-danger-outline btn-full",
              text: "Clear Active Update Notice",
              onClick: async () => {
                try {
                  await deleteDoc(doc(db, "households", hh.id, "appUpdates", "latest"));
                  showToast("Cleared active update popup.");
                  close();
                } catch (err) {
                  showToast(err.message || "Could not clear update notice.");
                }
              }
            })
          : null
      ])
    ]
  );
}

function render() {
  const root = document.getElementById("app");
  if (!root) return;
  root.replaceChildren();

  if (!state.firebaseReady) {
    root.appendChild(renderConfigSetup());
    return;
  }

  if (state.firebaseUser) {
    if (!state.household) {
      root.appendChild(renderOnboarding());
    } else {
      root.appendChild(renderDashboard());
    }
    return;
  }

  root.appendChild(state.authView === "email" ? renderEmailAuthPage() : renderAuthMain());
}

function boot() {
  applyTheme(state.theme);
  saveRoommateSession(null);
  const cfg = loadEffectiveFirebaseConfig();
  if (isConfigPlaceholder(cfg)) {
    state.firebaseReady = false;
    render();
    return;
  }

  firebaseApp = initializeApp({
    apiKey: cfg.apiKey,
    authDomain: cfg.authDomain,
    projectId: cfg.projectId,
    storageBucket: cfg.storageBucket,
    messagingSenderId: cfg.messagingSenderId,
    appId: cfg.appId
  });
  receiptAiModel = null;
  auth = getAuth(firebaseApp);
  db = getFirestore(firebaseApp, cfg.databaseId);
  state.firebaseReady = true;

  onAuthStateChanged(auth, (user) => {
    state.firebaseUser = user;
    if (user) {
      saveRoommateSession(null);
      ensureHomeownerProfileAndWatch(user).catch((err) => showToast(err.message || "Could not load profile."));
    } else {
      clearSubscriptions();
      state.household = null;
      state.userProfile = null;
      state.expenses = [];
      state.settlements = [];
      state.recurringBills = [];
      render();
    }
  });

  render();
}

boot();
