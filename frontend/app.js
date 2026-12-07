(() => {
  'use strict';
  const API = (window.APP_CONFIG && window.APP_CONFIG.backendUrl)
    || `http://${window.location.hostname || 'localhost'}:8080/api`;
  const MAX_HOURS_BY_TYPE = { DISCUSSION_ROOM: 3, SPORTS_COURT: 2, LAB_EQUIPMENT: 4 };
  const DAY_START_HOUR = 7;
  const DAY_END_HOUR = 24; // last selectable slot is 23:00-00:00
  const state = { role: null, student: null, facilities: [], bookings: [], selectedHours: [] };
  const $ = (selector, scope = document) => scope.querySelector(selector);
  const message = (selector, text = '', type = '') => { const el = $(selector); el.textContent = text; el.className = `message ${type}`; };
  const normalizeId = (id) => id.trim().toUpperCase();
  const maxHoursFor = (facility) => (facility && MAX_HOURS_BY_TYPE[facility.type]) || 3;
  const facilityById = (id) => state.facilities.find(f => f.id === id);
  const endLabel = (hour) => String(hour % 24).padStart(2, '0');

  async function request(path, options = {}) {
    try {
      const response = await fetch(`${API}${path}`, { headers: { 'Content-Type': 'application/json', ...(options.headers || {}) }, ...options });
      const data = await response.json().catch(() => ({}));
      if (!response.ok) throw new Error(data.error || `Request failed (${response.status}).`);
      return data;
    } catch (error) { throw new Error(error.message || 'Cannot reach the backend.'); }
  }
  function today() { return new Date().toISOString().slice(0, 10); }
  function showRole(role) { state.role = role; $('#login-gate').hidden = true; $('#student-view').hidden = role !== 'student'; $('#admin-view').hidden = role !== 'admin'; $('#logout-button').hidden = false; $('#chat-toggle').hidden = false; }
  function logout() { state.role = null; state.student = null; state.selectedHours = []; $('#student-view').hidden = true; $('#admin-view').hidden = true; $('#login-gate').hidden = false; $('#student-id').value = ''; $('#admin-password').value = ''; message('#login-message'); $('#chat-toggle').hidden = true; $('#chat-panel').hidden = true; }

  // ---- AI booking assistant chat ----
  const chatMessages = $('#chat-messages');
  function addChatMessage(text, sender) {
    const bubble = document.createElement('div');
    bubble.className = `chat-message ${sender}`;
    bubble.textContent = text;
    chatMessages.append(bubble);
    chatMessages.scrollTop = chatMessages.scrollHeight;
  }
  async function sendChatQuestion(question) {
    addChatMessage(question, 'user');
    const typing = document.createElement('div');
    typing.className = 'chat-message bot typing';
    typing.textContent = 'Thinking...';
    chatMessages.append(typing);
    chatMessages.scrollTop = chatMessages.scrollHeight;
    $('#chat-send').disabled = true;
    try {
      const data = await request('/ai-chat', { method: 'POST', body: JSON.stringify({ question }) });
      typing.remove();
      addChatMessage(data.reply || 'Sorry, I could not produce an answer.', 'bot');
    } catch (error) {
      typing.remove();
      addChatMessage(`The AI assistant is unavailable right now (${error.message}). You can still book facilities normally.`, 'bot');
    } finally {
      $('#chat-send').disabled = false;
      $('#chat-input').focus();
    }
  }
  $('#chat-toggle').addEventListener('click', () => { $('#chat-panel').hidden = false; $('#chat-toggle').hidden = true; $('#chat-input').focus(); });
  $('#chat-close').addEventListener('click', () => { $('#chat-panel').hidden = true; $('#chat-toggle').hidden = false; });
  $('#chat-form').addEventListener('submit', event => {
    event.preventDefault();
    const input = $('#chat-input');
    const question = input.value.trim();
    if (!question) return;
    input.value = '';
    sendChatQuestion(question);
  });
  function renderFacilities() {
    const select = $('#facility-id');
    select.innerHTML = state.facilities.map(f => `<option value="${f.id}">${f.name} · ${f.capacity} people · max ${maxHoursFor(f)} hr/booking</option>`).join('');
  }
  function occupiedHours() {
    const facilityId = $('#facility-id').value, date = $('#booking-date').value;
    const hours = new Set();
    state.bookings.filter(b => b.facilityId === facilityId && b.date === date && ['CONFIRMED', 'CHECKED_IN', 'PRESENT'].includes(b.status)).forEach(b => { for (let h = b.startHour; h < b.endHour; h += 1) hours.add(h); });
    return hours;
  }
  function isToday(date) { return date === today(); }
  function currentHour() { return new Date().getHours(); }
  function dailyCategoryHoursBooked(facilityId, date) {
    const facility = facilityById(facilityId);
    if (!facility) return 0;
    return state.bookings
      .filter(b => b.studentId === state.student.studentId && b.date === date
        && ['CONFIRMED', 'CHECKED_IN', 'PRESENT'].includes(b.status)
        && (facilityById(b.facilityId) || {}).type === facility.type)
      .reduce((sum, b) => sum + (b.endHour - b.startHour), 0);
  }
  function renderAvailability() {
    const bar = $('#availability-bar');
    if (!$('#facility-id').value || !$('#booking-date').value) { bar.innerHTML = ''; return; }
    const occupied = occupiedHours();
    const date = $('#booking-date').value;
    const pastCutoff = isToday(date) ? currentHour() : -1;
    state.selectedHours = state.selectedHours.filter(h => !occupied.has(h) && h >= pastCutoff);
    bar.innerHTML = '';
    for (let hour = DAY_START_HOUR; hour < DAY_END_HOUR; hour += 1) {
      const label = `${String(hour).padStart(2, '0')}:00–${endLabel(hour + 1)}:00`;
      const isPast = hour < pastCutoff;
      const button = document.createElement('button'); button.type = 'button'; button.className = `hour-slot${state.selectedHours.includes(hour) ? ' selected' : ''}`; button.textContent = label; button.disabled = occupied.has(hour) || isPast; button.title = button.disabled ? (isPast ? 'Time has passed' : 'Occupied') : `Select ${label}`; button.addEventListener('click', () => selectHour(hour)); bar.append(button);
    }
    const total = DAY_END_HOUR - DAY_START_HOUR;
    const free = total - occupied.size;
    $('#availability-summary').textContent = `${free} of ${total} hours available`;
    updateBookingButton();
  }
  function selectHour(hour) {
    const selected = state.selectedHours;
    if (selected.includes(hour)) { state.selectedHours = []; }
    else if (!selected.length) { state.selectedHours = [hour]; }
    else {
      const min = Math.min(...selected), max = Math.max(...selected);
      if (hour === min - 1 || hour === max + 1) {
        const maxHours = maxHoursFor(facilityById($('#facility-id').value));
        if (selected.length + 1 > maxHours) { message('#booking-message', `This facility allows at most ${maxHours} hour(s) per booking.`, 'error'); return; }
        state.selectedHours = [...selected, hour].sort((a, b) => a - b);
      }
      else state.selectedHours = [hour];
    }
    renderAvailability();
  }
  function updateBookingButton() {
    const hours = state.selectedHours, selected = $('#selected-time');
    const belowThreshold = state.student && state.student.creditScore < 70;
    $('#book-button').disabled = !hours.length || belowThreshold;
    $('#book-button').textContent = belowThreshold ? 'Booking restricted (credit below 70)' : 'Confirm booking';
    selected.textContent = hours.length ? `${String(Math.min(...hours)).padStart(2, '0')}:00 – ${endLabel(Math.max(...hours) + 1)}:00` : 'No time selected';
  }
  function creditLabel(score) { return score >= 70 ? 'Eligible to book' : 'Booking restricted'; }
  function creditNote(score) {
    return score >= 70
      ? 'A credit score of 70 or above is required to make a booking.'
      : 'Your credit score is below 70. Please contact the admin for more inquiries.';
  }
  function renderStudent(profile) {
    $('#student-name').textContent = profile.name || profile.studentId; $('#credit-score').textContent = profile.creditScore; $('#credit-status').textContent = creditLabel(profile.creditScore); $('#credit-status').style.background = profile.creditScore >= 70 ? '' : '#fff0f0'; $('#credit-status').style.color = profile.creditScore >= 70 ? '' : '#a92c2c';
    $('#credit-note').textContent = creditNote(profile.creditScore);
    const history = $('#credit-history'); history.innerHTML = '';
    const deleteAllButton = $('#delete-history-button');
    if (deleteAllButton) deleteAllButton.hidden = !profile.history?.length;
    if (!profile.history?.length) history.innerHTML = '<li class="empty-state">No credit activity yet.</li>';
    else profile.history.slice().reverse().forEach((item, position) => {
      const li = document.createElement('li'); li.className = 'history-entry';
      li.innerHTML = `<span>${item.reason}<br><small>${item.timestamp.replace('T', ' ')}</small></span><span class="history-right"><strong class="history-delta ${item.delta >= 0 ? 'plus' : 'minus'}">${item.delta >= 0 ? '+' : ''}${item.delta}</strong><button class="icon-button history-delete" type="button" title="Delete this entry" aria-label="Delete this credit history entry" data-index="${position}">🗑</button></span>`;
      history.append(li);
    });
    history.querySelectorAll('.history-delete').forEach(button => button.addEventListener('click', () => {
      confirmHistoryDelete(`Delete this credit history entry? This process is irreversible.`, () => deleteHistoryEntry(button.dataset.index));
    }));
    updateBookingButton();
  }
  async function deleteHistoryEntry(index) {
    try {
      const profile = await request('/student/history/delete', { method: 'POST', body: JSON.stringify({ studentId: state.student.studentId, index: Number(index) }) });
      state.student = profile; renderStudent(profile);
      message('#booking-message', 'Credit history entry deleted.', 'success');
    } catch (e) { message('#booking-message', e.message, 'error'); }
  }
  async function deleteAllHistory() {
    try {
      const profile = await request('/student/history/delete', { method: 'POST', body: JSON.stringify({ studentId: state.student.studentId }) });
      state.student = profile; renderStudent(profile);
      message('#booking-message', 'All credit history entries deleted.', 'success');
    } catch (e) { message('#booking-message', e.message, 'error'); }
  }
  function confirmHistoryDelete(text, onConfirm) {
    $('#history-confirm-text').textContent = text;
    const modal = $('#history-confirm-modal');
    modal.hidden = false;
    $('#history-confirm-yes').onclick = () => { modal.hidden = true; onConfirm(); };
  }
  function statusLabel(status) { return { CONFIRMED: 'Confirmed', CHECKED_IN: 'Present', PRESENT: 'Present', ABSENT: 'Absent / No-show', CANCELLED_NO_SHOW: 'Absent / No-show' }[status] || status.replaceAll('_', ' '); }
  function renderStudentBookings() {
    const list = $('#student-bookings'), mine = state.bookings.filter(b => b.studentId === state.student.studentId); list.innerHTML = '';
    if (!mine.length) { list.innerHTML = '<p class="muted">You have no bookings yet.</p>'; return; }
    const names = Object.fromEntries(state.facilities.map(f => [f.id, f.name]));
    mine.sort((a, b) => `${b.date}${b.startHour}`.localeCompare(`${a.date}${a.startHour}`)).forEach(booking => {
      const el = $('#booking-template').content.cloneNode(true);
      $('.booking-facility', el).textContent = names[booking.facilityId] || booking.facilityId;
      $('.booking-details', el).textContent = `${booking.date} · ${booking.startHour}:00–${endLabel(booking.endHour)}:00 · ${booking.groupSize} person${booking.groupSize === 1 ? '' : 's'}`;
      $('.booking-status', el).textContent = statusLabel(booking.status);
      const checkin = $('.checkin-button', el);
      if (booking.status !== 'CONFIRMED') checkin.remove(); else checkin.addEventListener('click', () => checkIn(booking.bookingId));
      list.append(el);
    });
  }
  async function loadStudentData() { const [profile, bookings] = await Promise.all([request(`/student?studentId=${encodeURIComponent(state.student.studentId)}`), request('/bookings')]); state.student = profile; state.bookings = bookings; renderStudent(profile); renderAvailability(); renderStudentBookings(); }
  async function checkIn(bookingId) { try { await request('/checkin', { method: 'POST', body: JSON.stringify({ bookingId, studentId: state.student.studentId }) }); await loadStudentData(); message('#booking-message', 'Checked in successfully.', 'success'); } catch (e) { message('#booking-message', e.message, 'error'); } }
  function stat(label, value) { return `<article class="stat"><strong>${value ?? '—'}</strong><span>${label}</span></article>`; }
  const selectedBookings = new Set();
  function updateAdminToolbar() {
    const count = selectedBookings.size;
    const heading = $('#operations-heading');
    const toolbar = $('#selection-toolbar');
    if (count > 0) {
      heading.hidden = true; toolbar.hidden = false;
      $('#selection-count').textContent = `${count} Selected`;
    } else {
      heading.hidden = false; toolbar.hidden = true;
    }
  }
  function clearSelection() { selectedBookings.clear(); document.querySelectorAll('.select-booking').forEach(box => { box.checked = false; }); updateAdminToolbar(); }
  function renderAdminBookings() {
    const list = $('#admin-bookings'); list.innerHTML = '';
    if (!state.bookings.length) { list.innerHTML = '<p class="muted">No bookings in the system yet.</p>'; return; }
    const names = Object.fromEntries(state.facilities.map(f => [f.id, f.name]));
    state.bookings.slice().sort((a, b) => `${b.date}${b.startHour}`.localeCompare(`${a.date}${a.startHour}`)).forEach(booking => {
      const item = document.createElement('article'); item.className = 'booking-item';
      const deletable = true;
      const active = booking.status === 'CONFIRMED' || booking.status === 'CHECKED_IN';
      const alreadyLeft = !!booking.leaveTime;
      let actions = '';
      if (active && !alreadyLeft) {
        actions = `<button class="secondary attendance-button" type="button" data-booking="${booking.bookingId}" data-attendance="PRESENT">Mark Present</button>`
          + `<button class="secondary attendance-button" type="button" data-booking="${booking.bookingId}" data-attendance="ABSENT">Mark absent</button>`
          + `<button class="secondary attendance-button" type="button" data-booking="${booking.bookingId}" data-attendance="LEAVING_LATE">Leaving late</button>`
          + `<input class="leave-time" type="time" data-booking="${booking.bookingId}" aria-label="Leaving time for ${booking.bookingId}">`;
      }
      if (deletable) actions += `<button class="danger delete-button" type="button" data-booking="${booking.bookingId}">Delete booking</button>`;
      item.innerHTML = `<div class="booking-main"><input type="checkbox" class="select-booking" data-booking="${booking.bookingId}" aria-label="Select booking ${booking.bookingId}"><div><strong>#${booking.bookingId} · ${booking.studentId}</strong><p class="booking-details">${names[booking.facilityId] || booking.facilityId} · ${booking.date}<br>${booking.startHour}:00–${endLabel(booking.endHour)}:00${booking.leaveTime ? ` · left ${booking.leaveTime}` : ''}</p></div></div>
        <div class="booking-actions"><span class="booking-status">${statusLabel(booking.status)}</span>${actions}</div>`;
      list.append(item);
    });
    list.querySelectorAll('.attendance-button').forEach(button => button.addEventListener('click', () => {
      const bookingId = button.dataset.booking;
      const leaveInput = list.querySelector(`.leave-time[data-booking="${bookingId}"]`);
      markAttendance(bookingId, button.dataset.attendance, leaveInput && leaveInput.value ? leaveInput.value : null);
    }));
    list.querySelectorAll('.delete-button').forEach(button => button.addEventListener('click', () => confirmDelete([button.dataset.booking])));
    list.querySelectorAll('.select-booking').forEach(box => {
      box.checked = selectedBookings.has(box.dataset.booking);
      box.addEventListener('change', () => {
        if (box.checked) selectedBookings.add(box.dataset.booking); else selectedBookings.delete(box.dataset.booking);
        updateAdminToolbar();
      });
    });
    updateAdminToolbar();
  }
  function confirmDelete(bookingIds) {
    $('#confirm-text').textContent = bookingIds.length === 1
      ? `Delete booking ${bookingIds[0]}? Its time slots will become available to other students.`
      : `Delete ${bookingIds.length} selected bookings? Their time slots will become available to other students.`;
    const modal = $('#confirm-modal');
    modal.hidden = false;
    $('#confirm-yes').onclick = async () => {
      modal.hidden = true;
      let ok = 0, fail = 0;
      for (const id of bookingIds) {
        try { await request('/admin/delete-booking', { method: 'POST', body: JSON.stringify({ bookingId: id }) }); ok++; }
        catch (e) { fail++; message('#attendance-message', `Failed to delete ${id}: ${e.message}`, 'error'); }
      }
      clearSelection();
      await loadAdminData();
      if (ok) message('#attendance-message', `${ok} booking${ok === 1 ? '' : 's'} deleted and the time slots released.`, 'success');
    };
  }
  async function bulkAttendance(attendance) {
    const ids = [...selectedBookings];
    if (!ids.length) return;
    let ok = 0;
    for (const id of ids) {
      try { await request('/attendance', { method: 'POST', body: JSON.stringify({ bookingId: id, attendance }) }); ok++; }
      catch (e) { message('#attendance-message', `Could not update ${id}: ${e.message}`, 'error'); }
    }
    clearSelection();
    await loadAdminData();
    const notes = {
      PRESENT: `${ok} booking${ok === 1 ? '' : 's'} marked present.`,
      ABSENT: `${ok} booking${ok === 1 ? '' : 's'} marked absent — 10 credit points deducted per booking.`
    };
    if (ok) message('#attendance-message', notes[attendance] || `Updated ${ok} booking${ok === 1 ? '' : 's'}.`, 'success');
  }
  async function loadAdminData() {
    const [stats, facilities, bookings] = await Promise.all([request('/stats'), request('/facilities'), request('/bookings')]);
    state.facilities = facilities; state.bookings = bookings;
    $('#stats-grid').innerHTML = stat('Total bookings', stats.totalBookings) + stat('Present', `${stats.checkedInCount} (${Number(stats.checkedInPercentage).toFixed(0)}%)`) + stat('No-shows', `${stats.noShowCount} (${Number(stats.noShowPercentage).toFixed(0)}%)`) + stat('Peak hour', stats.peakHour >= 0 ? `${String(stats.peakHour).padStart(2, '0')}:00` : 'No data');
    renderAdminBookings();
  }
  async function markAttendance(bookingId, attendance, leaveTime) {
    try {
      const body = { bookingId, attendance };
      if (leaveTime) body.leaveTime = leaveTime;
      if (attendance === 'LEAVING_LATE' && !leaveTime) return message('#attendance-message', 'Fill in the leaving time before clicking "Leaving late".', 'error');
      await request('/attendance', { method: 'POST', body: JSON.stringify(body) });
      await loadAdminData();
      const notes = { PRESENT: 'marked present', ABSENT: 'marked absent — 10 credit points deducted', LEAVING_LATE: 'leaving time recorded (late penalty applied if beyond 5 minutes)' };
      message('#attendance-message', `Booking ${bookingId} ${notes[attendance]}.`, 'success');
    } catch (e) { message('#attendance-message', e.message, 'error'); }
  }
  async function loginStudent(event) { event.preventDefault(); const studentId = normalizeId($('#student-id').value); if (!/^S\d{3}$/.test(studentId)) return message('#login-message', 'Enter a student ID from S001 to S999.', 'error'); try { const profile = await request(`/student?studentId=${encodeURIComponent(studentId)}`); state.student = profile; const [facilities, bookings] = await Promise.all([request('/facilities'), request('/bookings')]); state.facilities = facilities; state.bookings = bookings; $('#booking-date').value = today(); $('#booking-date').min = today(); renderFacilities(); renderStudent(profile); renderAvailability(); renderStudentBookings(); message('#booking-message'); showRole('student'); } catch (e) { message('#login-message', e.message, 'error'); } }
  async function loginAdmin(event) { event.preventDefault(); if ($('#admin-password').value !== 'admin123') return message('#login-message', 'Incorrect password.', 'error'); try { await loadAdminData(); message('#attendance-message'); showRole('admin'); } catch (e) { message('#login-message', e.message, 'error'); } }
  $('#student-login-form').addEventListener('submit', loginStudent); $('#admin-login-form').addEventListener('submit', loginAdmin);
  document.querySelectorAll('[data-login-role]').forEach(button => button.addEventListener('click', () => { const admin = button.dataset.loginRole === 'admin'; document.querySelectorAll('[data-login-role]').forEach(tab => { tab.classList.toggle('active', tab === button); tab.setAttribute('aria-selected', tab === button); }); $('#student-login-form').hidden = admin; $('#admin-login-form').hidden = !admin; message('#login-message'); }));
  $('#logout-button').addEventListener('click', logout); $('#refresh-student').addEventListener('click', () => loadStudentData().catch(e => message('#booking-message', e.message, 'error'))); $('#refresh-admin').addEventListener('click', () => loadAdminData().catch(e => message('#attendance-message', e.message, 'error')));
  $('#facility-id').addEventListener('change', () => { state.selectedHours = []; renderAvailability(); }); $('#booking-date').addEventListener('change', () => { state.selectedHours = []; renderAvailability(); });
  $('#booking-form').addEventListener('submit', async event => {
    event.preventDefault();
    if (!state.selectedHours.length) return;
    const date = $('#booking-date').value;
    const facilityId = $('#facility-id').value;
    if (date < today()) return message('#booking-message', 'You cannot book a date that has passed.', 'error');
    if (isToday(date) && Math.min(...state.selectedHours) < currentHour()) return message('#booking-message', 'You cannot book a time that has already passed today.', 'error');
    const startHour = Math.min(...state.selectedHours), endHour = Math.max(...state.selectedHours) + 1;
    const maxHours = maxHoursFor(facilityById(facilityId));
    const alreadyBooked = dailyCategoryHoursBooked(facilityId, date);
    if (alreadyBooked + (endHour - startHour) > maxHours) {
      return message('#booking-message', `Daily limit reached: you can book at most ${maxHours} hour(s) per day across all facilities of this category, and you already have ${alreadyBooked} hour(s) on ${date}.`, 'error');
    }
    try { await request('/bookings', { method: 'POST', body: JSON.stringify({ studentId: state.student.studentId, facilityId, date, startHour, endHour, groupSize: Number($('#group-size').value) }) }); state.selectedHours = []; await loadStudentData(); message('#booking-message', 'Booking confirmed.', 'success'); } catch (e) { await loadStudentData().catch(() => {}); message('#booking-message', e.message, 'error'); }
  });
  $('#credit-form').addEventListener('submit', async event => { event.preventDefault(); try { const profile = await request('/admin/credit', { method: 'POST', body: JSON.stringify({ studentId: normalizeId($('#credit-student-id').value), newScore: Number($('#new-score').value), reason: $('#credit-reason').value.trim() || 'Manual adjustment by Admin' }) }); message('#credit-message', `${profile.studentId} updated to ${profile.creditScore}.`, 'success'); $('#credit-form').reset(); } catch (e) { message('#credit-message', e.message, 'error'); } });
  $('#deselect-button').addEventListener('click', clearSelection);
  $('#bulk-present-button').addEventListener('click', () => bulkAttendance('PRESENT'));
  $('#bulk-absent-button').addEventListener('click', () => bulkAttendance('ABSENT'));
  $('#bulk-delete-button').addEventListener('click', () => { const ids = [...selectedBookings]; if (ids.length) confirmDelete(ids); });
  $('#confirm-cancel').addEventListener('click', () => { $('#confirm-modal').hidden = true; });
  $('#confirm-modal').addEventListener('click', event => { if (event.target === $('#confirm-modal')) $('#confirm-modal').hidden = true; });
  $('#delete-history-button').addEventListener('click', () => confirmHistoryDelete('Delete ALL credit history entries? This process is irreversible.', deleteAllHistory));
  $('#history-confirm-cancel').addEventListener('click', () => { $('#history-confirm-modal').hidden = true; });
  $('#history-confirm-modal').addEventListener('click', event => { if (event.target === $('#history-confirm-modal')) $('#history-confirm-modal').hidden = true; });
})();
