import { initializeApp } from "https://www.gstatic.com/firebasejs/11.6.0/firebase-app.js";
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
} from "https://www.gstatic.com/firebasejs/11.6.0/firebase-auth.js";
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
  serverTimestamp
} from "https://www.gstatic.com/firebasejs/11.6.0/firebase-firestore.js";
import { DEFAULT_FIREBASE_CONFIG } from "./firebase-config.js";

const THEME_KEY = "roomledger_theme_mode";
const ROOMMATE_SESSION_KEY = "roomledger_roommate_session";
const WEB_CONFIG_OVERRIDE_KEY = "roomledger_firebase_web_config";

const CATEGORIES = [
  { id: "HOUSE_RENT", label: "House Rent" },
  { id: "ELECTRICITY", label: "Electricity & Utilities" },
  { id: "INTERNET", label: "Internet" },
  { id: "FOOD_GROCERIES", label: "Food & Groceries" },
  { id: "OTHER", label: "Household & Other" }
];

const state = {
  theme: localStorage.getItem(THEME_KEY) === "dark" ? "dark" : "light",
  authView: "main", // "main" | "email"
  emailMode: "signin", // "signin" | "signup"
  authError: null,
  authInfo: null,
  authBusy: false,
  firebaseReady: false,
  firebaseUser: null,
  roommateSession: loadRoommateSession(),
  userProfile: null,
  household: null,
  expenses: [],
  settlements: [],
  recurringBills: [],
  selectedMonthKey: currentMonthKey(),
  activeTab: "sheet", // "sheet" | "expenses" | "bills" | "settings"
  modal: null, // null | "add_expense" | "settle" | "config"
  settleTarget: null,
  prefillCode: readCodeFromUrl()
};

let auth = null;
let db = null;
let unsubscribers = [];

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

function clearSubscriptions() {
  for (const unsub of unsubscribers) {
    try {
      unsub();
    } catch {
      // ignore
    }
  }
  unsubscribers = [];
}

function subscribeHouseholdData(householdId, accessCode, homeownerUid) {
  clearSubscriptions();

  const hhRef = doc(db, "households", householdId);
  unsubscribers.push(
    onSnapshot(
      hhRef,
      (snap) => {
        state.household = snap.exists() ? { id: snap.id, ...snap.data() } : null;
        render();
      },
      (err) => {
        showToast(err.message || "Could not sync household.");
      }
    )
  );

  const subFilter = homeownerUid
    ? where("memberUids", "array-contains", homeownerUid)
    : where("accessCode", "==", accessCode);

  const watchSub = (subName, setter) => {
    const q = query(collection(db, "households", householdId, subName), subFilter);
    unsubscribers.push(
      onSnapshot(
        q,
        (snap) => {
          setter(snap.docs.map((d) => ({ id: d.id, ...d.data() })));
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

  watchSub("expenses", (list) => { state.expenses = list; });
  watchSub("settlements", (list) => { state.settlements = list; });
  watchSub("recurringBills", (list) => { state.recurringBills = list; });
}

async function ensureHomeownerProfileAndWatch(user) {
  clearSubscriptions();
  const userRef = doc(db, "users", user.uid);
  const existing = await getDoc(userRef);
  const safeName = (user.displayName || user.email?.split("@")[0] || "Homeowner").trim().slice(0, 80) || "Homeowner";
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

  unsubscribers.push(
    onSnapshot(userRef, (snap) => {
      state.userProfile = snap.exists() ? snap.data() : null;
      const hhId = state.userProfile?.householdId;
      if (hhId && state.household?.id !== hhId) {
        subscribeHouseholdData(hhId, null, user.uid);
      } else if (!hhId) {
        state.household = null;
        state.expenses = [];
        state.settlements = [];
        state.recurringBills = [];
        render();
      }
    })
  );
}

async function joinAsRoommate(rawCode, rawUsername) {
  const code = rawCode.trim().toUpperCase().replace(/[^A-Z0-9]/g, "");
  const username = rawUsername.trim().slice(0, 60);
  if (!/^[A-Z0-9]{6,10}$/.test(code)) {
    throw new Error("Enter a valid Homeowner Code (6–10 letters/numbers).");
  }
  if (!username) {
    throw new Error("Enter your username to join.");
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
  const entries = Object.entries(hh.members || {});
  const match = entries.find(([, p]) => (p.name || "").trim().toLowerCase() === username.toLowerCase());

  let memberId;
  let resolvedName;
  if (match) {
    memberId = match[0];
    resolvedName = match[1].name || username;
  } else {
    if (entries.length >= 16) throw new Error("This household has reached its roommate limit.");
    const slotId = `rm_${crypto.randomUUID().replace(/-/g, "").slice(0, 10)}`;
    await updateDoc(hhRef, {
      [`members.${slotId}`]: {
        name: username,
        avatarColorHex: "#374151",
        openingBalanceCents: 0,
        linkedUid: ""
      },
      updatedAt: serverTimestamp()
    });
    memberId = slotId;
    resolvedName = username;
  }

  const session = { householdId, homeownerCode: code, memberId, username: resolvedName };
  saveRoommateSession(session);
  subscribeHouseholdData(householdId, code, null);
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
  return state.firebaseUser ? state.firebaseUser.uid : state.roommateSession?.memberId || "";
}

async function saveExpenseWeb({ title, category, totalCents, paidByMemberId, note, splitRentAndElectricity }) {
  const hh = state.household;
  if (!hh) throw new Error("No household loaded.");
  const actorId = activeActorId();
  const ids = Object.keys(hh.members || {});
  const monthKey = state.selectedMonthKey;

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
    if (!rentAlreadyExists) {
      const rentRef = doc(collection(db, "households", hh.id, "expenses"));
      batch.set(rentRef, {
        title: "House Rent",
        merchant: "",
        category: "HOUSE_RENT",
        monthKey,
        totalCents: fixedRent,
        paidByMemberId,
        splitType: "EQUAL",
        splits: computeEqualSplits(fixedRent, ids),
        note: "Fixed monthly house rent (auto-split)",
        hasReceipt: false,
        accessCode: hh.inviteCode,
        memberUids: hh.memberUids,
        createdByUid: actorId,
        createdAt: serverTimestamp(),
        updatedAt: serverTimestamp()
      });
    }
    const elecRef = doc(collection(db, "households", hh.id, "expenses"));
    batch.set(elecRef, {
      title: "Room Electricity",
      merchant: "",
      category: "ELECTRICITY",
      monthKey,
      totalCents: elecCents,
      paidByMemberId,
      splitType: "EQUAL",
      splits: computeEqualSplits(elecCents, ids),
      note: note?.trim().slice(0, 300) || `Auto-split from ${formatMoney(totalCents, hh.currencySymbol)} total bill`,
      hasReceipt: false,
      accessCode: hh.inviteCode,
      memberUids: hh.memberUids,
      createdByUid: actorId,
      createdAt: serverTimestamp(),
      updatedAt: serverTimestamp()
    });
    await batch.commit();
    showToast(`Split: Rent ${formatMoney(fixedRent, hh.currencySymbol)} + Electricity ${formatMoney(elecCents, hh.currencySymbol)}`);
    return;
  }

  const payload = {
    title: title.trim().slice(0, 120) || "Expense",
    merchant: "",
    category,
    monthKey,
    totalCents,
    paidByMemberId,
    splitType: "EQUAL",
    splits: computeEqualSplits(totalCents, ids),
    hasReceipt: false,
    accessCode: hh.inviteCode,
    memberUids: hh.memberUids,
    createdByUid: actorId,
    createdAt: serverTimestamp(),
    updatedAt: serverTimestamp()
  };
  if (note && note.trim()) payload.note = note.trim().slice(0, 300);

  await addDoc(collection(db, "households", hh.id, "expenses"), payload);
  showToast("Expense saved & synced!");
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

async function deleteExpenseWeb(expenseId) {
  if (!state.household) return;
  await deleteDoc(doc(db, "households", state.household.id, "expenses", expenseId));
  showToast("Expense removed");
}

async function exitSession() {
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
  const codeInput = el("input", {
    class: "input mono",
    placeholder: "e.g., K7M9P4X2",
    maxlength: "10",
    value: state.prefillCode
  });
  codeInput.addEventListener("input", () => {
    codeInput.value = codeInput.value.toUpperCase().replace(/[^A-Z0-9]/g, "").slice(0, 10);
    state.prefillCode = codeInput.value;
  });

  const userInput = el("input", {
    class: "input",
    placeholder: "e.g., Alif or Moudud",
    maxlength: "60"
  });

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
      el("span", { class: "hero-pill", text: "No Sign-Up Needed for Roommates" })
    ]),
    state.authError ? el("div", { class: "banner banner-error", text: state.authError }) : null,
    el("div", { class: "card col" }, [
      el("h2", { class: "title-md", text: "Join as Roommate" }),
      el("div", { class: "field" }, [el("label", { text: "Homeowner Code" }), codeInput]),
      el("div", { class: "field" }, [el("label", { text: "Your Username" }), userInput]),
      el("button", {
        class: "btn btn-primary btn-full",
        text: state.authBusy ? "Joining..." : "Enter Room",
        disabled: state.authBusy,
        onClick: async () => {
          state.authError = null;
          state.authBusy = true;
          render();
          try {
            await joinAsRoommate(codeInput.value, userInput.value);
          } catch (err) {
            state.authError = err.message || "Could not join room.";
          } finally {
            state.authBusy = false;
            render();
          }
        }
      })
    ]),
    el("div", { class: "divider-label", text: "HOMEOWNER" }),
    el("div", { class: "card col" }, [
      el("h3", { class: "title-sm", text: "Are you the Homeowner?" }),
      el("button", {
        class: "btn btn-outline btn-full",
        text: "Sign in with Google",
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
    ])
  ]);
}

function renderEmailAuthPage() {
  const isSignup = state.emailMode === "signup";
  const nameInput = el("input", { class: "input", placeholder: "e.g., Sajib", maxlength: "80" });
  const emailInput = el("input", { class: "input", type: "email", placeholder: "you@example.com", maxlength: "160" });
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
        el("h1", { class: "title-lg", text: isSignup ? "Create Homeowner Account" : "Homeowner Email Sign-In" }),
        el("p", { class: "muted", text: "RoomLedger · Syncs live with your Android app" })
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
      text: "Back to all sign-in options",
      onClick: () => { state.authView = "main"; render(); }
    })
  ]);
}

function renderOnboarding() {
  const roomInput = el("input", { class: "input", placeholder: "e.g., MARFA or Apt 4B", maxlength: "60" });
  const rmInput = el("input", { class: "input", placeholder: "e.g., Alif, Moudud" });
  const curInput = el("input", { class: "input", value: "$", maxlength: "4", style: "max-width:120px" });

  return el("div", { class: "auth-shell" }, [
    el("div", { class: "row-between" }, [
      el("div", {}, [
        el("span", { class: "label-xs", text: "HOMEOWNER SETUP" }),
        el("h1", { class: "title-lg", text: "Set up your home" })
      ]),
      el("button", { class: "btn btn-ghost", text: "Sign Out", onClick: exitSession })
    ]),
    el("div", { class: "card col" }, [
      el("p", {
        class: "muted",
        text: "Creates your live Firestore household synced with the Android app (includes fixed House Rent and Internet)."
      }),
      el("div", { class: "field" }, [el("label", { text: "Household Name" }), roomInput]),
      el("div", { class: "field" }, [el("label", { text: "Roommates (optional, comma-separated)" }), rmInput]),
      el("div", { class: "field" }, [el("label", { text: "Currency Symbol" }), curInput]),
      el("button", {
        class: "btn btn-primary btn-full",
        text: "Create Home & Get Code",
        onClick: async () => {
          try {
            await createHouseholdWeb(roomInput.value, rmInput.value, curInput.value);
          } catch (err) {
            showToast(err.message || "Could not create household.");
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
  const canCombined = hh.rentIncludesElectricity !== false && (Boolean(state.firebaseUser) || hh.allowRoommatesRentSplit !== false);
  const fixedRent = effectiveFixedRentCents(hh, state.recurringBills);

  let selectedCategory = "FOOD_GROCERIES";
  let combinedMode = false;

  const titleInput = el("input", { class: "input", placeholder: "e.g., Walmart Groceries" });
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

  return el("div", { class: "modal-backdrop", onClick: (e) => { if (e.target.classList.contains("modal-backdrop")) { state.modal = null; render(); } } }, [
    el("div", { class: "modal-card" }, [
      el("div", { class: "row-between" }, [
        el("h2", { class: "title-md", text: "Add Expense" }),
        el("button", { class: "btn btn-ghost", text: "Close", onClick: () => { state.modal = null; render(); } })
      ]),
      el("div", { class: "field" }, [el("label", { text: "Category" }), catSelect]),
      combinedWrap,
      previewBox,
      el("div", { class: "field" }, [el("label", { text: "Title" }), titleInput]),
      el("div", { class: "field" }, [el("label", { text: `Amount (${sym})` }), amountInput]),
      el("div", { class: "field" }, [el("label", { text: "Paid By" }), payerSelect]),
      el("div", { class: "field" }, [el("label", { text: "Note (optional)" }), noteInput]),
      el("button", {
        class: "btn btn-primary btn-full",
        text: "Save Expense",
        onClick: async () => {
          const cents = parseAmountToCents(amountInput.value);
          if (!cents) {
            showToast("Enter a valid positive amount.");
            return;
          }
          try {
            await saveExpenseWeb({
              title: titleInput.value || CATEGORIES.find((c) => c.id === catSelect.value)?.label || "Expense",
              category: catSelect.value,
              totalCents: cents,
              paidByMemberId: payerSelect.value,
              note: noteInput.value,
              splitRentAndElectricity: combinedMode
            });
            state.modal = null;
            render();
          } catch (err) {
            showToast(err.message || "Could not save expense.");
          }
        }
      })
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

function renderDashboard() {
  const hh = state.household;
  const sym = hh.currencySymbol || "$";
  const summary = calculateMonthlySheet();
  const availMonths = computeAvailableMonthKeys();
  const monthIdx = availMonths.indexOf(state.selectedMonthKey);
  const myId = activeActorId();
  const myRow = summary.memberRows.find((r) => r.memberId === myId);
  const isHomeowner = Boolean(state.firebaseUser);

  const myPending = myRow?.thisMonthPendingCents || 0;
  const statusText = myPending < 0
    ? `You are owed ${formatMoney(-myPending, sym)}`
    : myPending > 0
      ? `You owe ${formatMoney(myPending, sym)}`
      : "You're all settled up";
  const statusDotColor = myPending < 0 ? "#4ade80" : myPending > 0 ? "#fb7185" : "#e5e7eb";

  const mainChildren = [
    // Header
    el("div", { class: "row-between", style: "margin-bottom:14px" }, [
      el("div", {}, [
        el("h1", { class: "title-lg", text: hh.name }),
        el("p", { class: "muted", text: `${summary.memberRows.length} roommates · Code ${hh.inviteCode}` })
      ]),
      el("div", { class: "row" }, [
        el("button", {
          class: "btn btn-primary",
          text: "+ Expense",
          onClick: () => { state.modal = "add_expense"; render(); }
        })
      ])
    ])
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
          el("span", { class: "hero-pill", text: isHomeowner ? `Owner · ${myRow?.name || "You"}` : (myRow?.name || "Roommate") })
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
  } else if (state.activeTab === "expenses") {
    mainChildren.push(
      el("div", { class: "card col" }, [
        el("div", { class: "row-between" }, [
          el("h2", { class: "title-md", text: `${summary.monthLabel} Expenses (${summary.monthExpenses.length})` }),
          el("button", { class: "btn btn-tonal", text: "+ Add", onClick: () => { state.modal = "add_expense"; render(); } })
        ]),
        summary.monthExpenses.length === 0
          ? el("p", { class: "muted", text: "No expenses logged for this month yet." })
          : el("div", {}, summary.monthExpenses.map((exp) =>
              el("div", { class: "expense-row" }, [
                el("div", {}, [
                  el("div", { class: "title-sm", text: exp.title }),
                  el("div", {
                    class: "muted",
                    text: `${CATEGORIES.find((c) => c.id === exp.category)?.label || exp.category} · Paid by ${memberName(hh, exp.paidByMemberId)}`
                  })
                ]),
                el("div", { class: "row" }, [
                  el("span", { class: "mono title-sm", text: formatMoney(exp.totalCents, sym) }),
                  el("button", {
                    class: "btn btn-ghost",
                    text: "Delete",
                    onClick: () => deleteExpenseWeb(exp.id)
                  })
                ])
              ])
            ))
      ])
    );
  } else if (state.activeTab === "bills") {
    mainChildren.push(
      el("div", { class: "card col" }, [
        el("h2", { class: "title-md", text: "Fixed Monthly Bills" }),
        el("p", { class: "muted", text: "Synced in real time with your Android RoomLedger app." }),
        state.recurringBills.length === 0
          ? el("p", { class: "muted", text: "No fixed monthly bills configured yet." })
          : el("div", {}, state.recurringBills.map((bill) =>
              el("div", { class: "expense-row" }, [
                el("div", {}, [
                  el("div", { class: "title-sm", text: bill.title }),
                  el("div", { class: "muted", text: `Day ${bill.dueDayOfMonth || 1} · Paid by ${memberName(hh, bill.paidByMemberId)}` })
                ]),
                el("span", { class: "mono title-sm", text: formatMoney(bill.amountCents, sym) })
              ])
            ))
      ])
    );
  } else if (state.activeTab === "settings") {
    const shareUrl = `${window.location.origin}${window.location.pathname}?code=${hh.inviteCode}`;
    mainChildren.push(
      el("div", { class: "card row-between", style: "margin-bottom:14px" }, [
        el("div", {}, [
          el("div", { class: "title-sm", text: "Theme" }),
          el("div", { class: "muted", text: state.theme === "light" ? "Currently Light Mode" : "Currently Dark Mode" })
        ]),
        el("button", {
          class: "btn btn-tonal",
          text: state.theme === "light" ? "Dark Mode" : "Light Mode",
          onClick: () => {
            applyTheme(state.theme === "light" ? "dark" : "light");
            render();
          }
        })
      ]),
      el("div", { class: "card col", style: "margin-bottom:14px" }, [
        el("span", { class: "label-xs", text: "SHAREABLE HOMEOWNER CODE & WEB LINK" }),
        el("div", { class: "title-lg mono", text: hh.inviteCode }),
        el("p", { class: "muted mono", style: "word-break:break-all", text: shareUrl }),
        el("button", {
          class: "btn btn-tonal btn-full",
          text: "Copy Direct Web Invite Link",
          onClick: async () => {
            try {
              await navigator.clipboard.writeText(shareUrl);
              showToast("Web invite link copied!");
            } catch {
              showToast("Copy link: " + shareUrl);
            }
          }
        })
      ]),
      el("div", { class: "card col" }, [
        el("div", { class: "title-sm", text: isHomeowner ? `Homeowner · ${state.firebaseUser.email || ""}` : `Roommate · ${state.roommateSession?.username || ""}` }),
        el("button", {
          class: "btn btn-outline btn-full",
          text: isHomeowner ? "Sign Out" : "Leave Room",
          onClick: exitSession
        })
      ])
    );
  }

  return el("div", {}, [
    el("div", { class: "app-shell" }, mainChildren),
    el("nav", { class: "bottom-nav" }, [
      el("div", { class: "bottom-nav-inner" }, [
        ["sheet", "Sheet"],
        ["expenses", "Expenses"],
        ["bills", "Bills"],
        ["settings", "Settings"]
      ].map(([id, label]) =>
        el("button", {
          class: `nav-btn ${state.activeTab === id ? "active" : ""}`,
          text: label,
          onClick: () => { state.activeTab = id; render(); }
        })
      ))
    ]),
    state.modal === "add_expense" ? renderAddExpenseModal() : null,
    state.modal === "settle" ? renderSettleModal() : null
  ]);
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

  if (state.roommateSession && state.household) {
    root.appendChild(renderDashboard());
    return;
  }

  root.appendChild(state.authView === "email" ? renderEmailAuthPage() : renderAuthMain());
}

function boot() {
  applyTheme(state.theme);
  const cfg = loadEffectiveFirebaseConfig();
  if (isConfigPlaceholder(cfg)) {
    state.firebaseReady = false;
    render();
    return;
  }

  const app = initializeApp({
    apiKey: cfg.apiKey,
    authDomain: cfg.authDomain,
    projectId: cfg.projectId,
    storageBucket: cfg.storageBucket,
    messagingSenderId: cfg.messagingSenderId,
    appId: cfg.appId
  });
  auth = getAuth(app);
  db = getFirestore(app, cfg.databaseId);
  state.firebaseReady = true;

  onAuthStateChanged(auth, (user) => {
    state.firebaseUser = user;
    if (user) {
      saveRoommateSession(null);
      ensureHomeownerProfileAndWatch(user).catch((err) => showToast(err.message || "Could not load profile."));
    } else if (state.roommateSession) {
      subscribeHouseholdData(state.roommateSession.householdId, state.roommateSession.homeownerCode, null);
    } else {
      clearSubscriptions();
      state.household = null;
      render();
    }
  });

  render();
}

boot();
