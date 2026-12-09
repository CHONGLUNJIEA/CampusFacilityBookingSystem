package service;

import exception.AIServiceException;
import exception.LowCreditScoreException;
import exception.SlotConflictException;
import model.Bookable;
import model.Booking;
import model.DiscussionRoom;
import model.Facility;
import model.LabEquipment;
import model.SportsCourt;
import model.Student;
import storage.FileStorageManager;

import java.io.IOException;
import java.time.LocalDateTime;
import java.util.Objects;

public class BookingManager {
    private static final int NO_SHOW_CREDIT_PENALTY = 10;
    private static final int MIN_BOOKING_CREDIT = 70;
    private static final int LATE_GRACE_MINUTES = 5;
    private static final int MAX_LATE_PENALTY = 10;
    private static final int LATE_PENALTY_WINDOW_MINUTES = 3;
    private static final int MAX_FACILITIES = 50;
    private static final int MAX_STUDENTS = 1000;
    private static final int MAX_BOOKINGS = 500;
    private static final int MAX_CREDIT_HISTORY = 2000;

    private final Facility[] facilities = new Facility[MAX_FACILITIES];
    private int facilityCount = 0;
    private final Student[] students = new Student[MAX_STUDENTS];
    private int studentCount = 0;
    private final Booking[] bookings = new Booking[MAX_BOOKINGS];
    private int bookingCount = 0;
    private final String[] historyStudentIds = new String[MAX_CREDIT_HISTORY];
    private final String[] historyTimestamps = new String[MAX_CREDIT_HISTORY];
    private final int[] historyDeltas = new int[MAX_CREDIT_HISTORY];
    private final String[] historyReasons = new String[MAX_CREDIT_HISTORY];
    private int historyCount = 0;
    private final FileStorageManager storageManager;

    public BookingManager() throws IOException {
        this(new FileStorageManager());
    }

    public BookingManager(FileStorageManager storageManager) throws IOException {
        this.storageManager = Objects.requireNonNull(storageManager, "storageManager");
        loadStoredData();
        if (addSeedDataIfMissing()) {
            persistAll();
        }
    }

    public synchronized Booking createBooking(
            String studentId,
            String facilityId,
            String date,
            int startHour,
            int endHour,
            int groupSize
    ) throws LowCreditScoreException, SlotConflictException, IOException {
        Student student = findStudentById(studentId);
        if (student == null) {
            throw new IllegalArgumentException("Unknown student: " + studentId);
        }

        Facility facility = findFacilityById(facilityId);
        if (facility == null) {
            throw new IllegalArgumentException("Unknown facility: " + facilityId);
        }
        if (date == null || date.trim().isEmpty()) {
            throw new IllegalArgumentException("Booking date must not be empty.");
        }
        if (startHour < 0 || endHour > 24 || startHour >= endHour) {
            throw new IllegalArgumentException(
                    "Booking hours must satisfy 0 <= startHour < endHour <= 24.");
        }
        if (groupSize <= 0) {
            throw new IllegalArgumentException("Group size must be greater than zero.");
        }
        if (date.compareTo(java.time.LocalDate.now().toString()) < 0) {
            throw new IllegalArgumentException("Booking date must be today or later.");
        }
        if (date.equals(java.time.LocalDate.now().toString())
                && endHour <= java.time.LocalTime.now().getHour()) {
            throw new IllegalArgumentException(
                    "Booking time has already passed. Choose the current or a later hour.");
        }
        if (bookingCount >= bookings.length) {
            throw new IllegalStateException("Booking capacity has been reached.");
        }

        int requiredCredit = Math.max(MIN_BOOKING_CREDIT, facility.getRequiredMinCredit());
        if (student.getCreditScore() < requiredCredit) {
            throw new LowCreditScoreException(
                    "Credit score " + student.getCreditScore()
                            + " is below the " + requiredCredit
                            + " required for " + facility.getName() + ".",
                    student.getCreditScore(),
                    requiredCredit);
        }

        int durationHours = endHour - startHour;
        if (!((Bookable) facility).validateBookingRules(durationHours, groupSize)) {
            throw new IllegalArgumentException(
                    "Booking duration or group size violates the facility rules.");
        }

        int dailyLimitHours = dailyCategoryLimitHours(facility);
        int bookedHours = dailyCategoryHours(studentId, facility, date);
        if (bookedHours + durationHours > dailyLimitHours) {
            throw new IllegalArgumentException(
                    "Daily limit reached: a student can book at most " + dailyLimitHours
                            + " hour(s) per day across all " + facility.getFacilityType()
                            + " facilities. You already have " + bookedHours
                            + " hour(s) booked on " + date + ".");
        }

        if (hasOverlap(facilityId, date, startHour, endHour)) {
            String[] conflict = buildConflictMessage(
                    facility, date, startHour, endHour);
            throw new SlotConflictException(conflict[0], conflict[1]);
        }

        Booking booking = new Booking(
                nextBookingId(),
                studentId,
                facilityId,
                date,
                startHour,
                endHour,
                groupSize,
                "CONFIRMED"
        );
        bookings[bookingCount++] = booking;
        persistAll();
        return booking;
    }

    public synchronized Booking checkInBooking(String bookingId, String studentId)
            throws IOException {
        Booking booking = findBookingById(bookingId);
        if (booking == null) {
            throw new IllegalArgumentException("Unknown booking: " + bookingId);
        }
        if (!Objects.equals(booking.getStudentId(), studentId)) {
            throw new IllegalArgumentException("Booking does not belong to student: " + studentId);
        }

        String status = booking.getStatus();
        if ("CHECKED_IN".equals(status)) {
            throw new IllegalStateException("Booking has already been checked in.");
        }
        if (!"CONFIRMED".equals(status)) {
            throw new IllegalStateException("Only confirmed bookings can be checked in.");
        }

        booking.setStatus("CHECKED_IN");
        persistAll();
        return booking;
    }

    public synchronized Booking markAttendance(String bookingId, String attendance, String leaveTime)
            throws IOException {
        Booking booking = findBookingById(bookingId);
        if (booking == null) {
            throw new IllegalArgumentException("Unknown booking: " + bookingId);
        }
        String status = booking.getStatus();
        boolean present = "PRESENT".equalsIgnoreCase(attendance);
        boolean absent = "ABSENT".equalsIgnoreCase(attendance);
        boolean leavingLate = "LEAVING_LATE".equalsIgnoreCase(attendance);

        if (present) {
            if ("PRESENT".equals(status)) {
                throw new IllegalStateException("Booking is already marked present.");
            }
            if ("ABSENT".equals(status)) {
                throw new IllegalStateException("Absent bookings cannot be changed to present.");
            }
            if (!"CONFIRMED".equals(status) && !"CHECKED_IN".equals(status)) {
                throw new IllegalStateException("Only active bookings can be marked.");
            }
            booking.setStatus("PRESENT");
            booking.setLeaveTime(null);
            persistAll();
            return booking;
        }

        if (absent) {
            if ("ABSENT".equals(status)) {
                throw new IllegalStateException("Booking is already marked absent.");
            }
            if (!"CONFIRMED".equals(status) && !"CHECKED_IN".equals(status)
                    && !"PRESENT".equals(status)) {
                throw new IllegalStateException("Only active bookings can be marked.");
            }
            Student student = findStudentById(booking.getStudentId());
            if (student == null) {
                throw new IllegalStateException(
                        "Booking " + bookingId + " references a missing student.");
            }
            booking.setStatus("ABSENT");
            booking.setLeaveTime(null);
            student.deductCredit(NO_SHOW_CREDIT_PENALTY);
            appendCreditHistory(
                    booking.getStudentId(),
                    -NO_SHOW_CREDIT_PENALTY,
                    "Absent / no-show penalty for booking " + bookingId
                            + " (" + booking.getFacilityId() + ")");
            persistAll();
            return booking;
        }

        if (leavingLate) {
            if (!"PRESENT".equals(status) && !"CHECKED_IN".equals(status)
                    && !"CONFIRMED".equals(status)) {
                throw new IllegalStateException(
                        "Only active bookings can record a leaving time.");
            }
            if (booking.getLeaveTime() != null) {
                throw new IllegalStateException(
                        "A leaving time has already been recorded for this booking.");
            }
            if (leaveTime == null || leaveTime.trim().isEmpty()) {
                throw new IllegalArgumentException(
                        "A leaving time is required when marking leaving late.");
            }
            int penalty = lateDeparturePenalty(booking, leaveTime.trim());
            booking.setStatus("PRESENT");
            booking.setLeaveTime(leaveTime.trim());
            if (penalty > 0) {
                Student student = findStudentById(booking.getStudentId());
                if (student == null) {
                    throw new IllegalStateException(
                            "Booking " + bookingId + " references a missing student.");
                }
                student.deductCredit(penalty);
                appendCreditHistory(
                        booking.getStudentId(),
                        -penalty,
                        "Late departure penalty (" + penalty + " point(s)) for booking "
                                + bookingId + " (" + booking.getFacilityId()
                                + "), left at " + leaveTime.trim() + ")");
            }
            persistAll();
            return booking;
        }

        throw new IllegalArgumentException("Attendance must be PRESENT, ABSENT, or LEAVING_LATE.");
    }

    private int lateDeparturePenalty(Booking booking, String leaveTime) {
        String[] parts = leaveTime.split(":");
        if (parts.length != 2) {
            throw new IllegalArgumentException("Leaving time must be in HH:MM format.");
        }
        int leaveHour;
        int leaveMinute;
        try {
            leaveHour = Integer.parseInt(parts[0]);
            leaveMinute = Integer.parseInt(parts[1]);
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("Leaving time must be in HH:MM format.");
        }
        if (leaveHour < 0 || leaveHour > 23 || leaveMinute < 0 || leaveMinute > 59) {
            throw new IllegalArgumentException("Leaving time must be a valid HH:MM time.");
        }
        int endHour = booking.getEndHour() == 24 ? 24 : booking.getEndHour();
        int endMinute = (endHour % 24) * 60;
        int leaveMinutes = leaveHour * 60 + leaveMinute;
        int overdue = leaveMinutes - endMinute;
        if (overdue <= LATE_GRACE_MINUTES) {
            return 0;
        }
        int penalty = ((overdue - LATE_GRACE_MINUTES) + LATE_PENALTY_WINDOW_MINUTES - 1)
                / LATE_PENALTY_WINDOW_MINUTES;
        return Math.min(penalty, MAX_LATE_PENALTY);
    }

    private int dailyCategoryLimitHours(Facility facility) {
        return facility instanceof DiscussionRoom ? 3 : facility instanceof SportsCourt ? 2 : 4;
    }

    private int dailyCategoryHours(String studentId, Facility facility, String date) {
        int total = 0;
        for (int i = 0; i < bookingCount; i++) {
            Booking booking = bookings[i];
            String status = booking.getStatus();
            if (!booking.getStudentId().equals(studentId)
                    || !booking.getDate().equals(date)
                    || (!"CONFIRMED".equals(status) && !"CHECKED_IN".equals(status)
                    && !"PRESENT".equals(status))) {
                continue;
            }
            Facility booked = findFacilityById(booking.getFacilityId());
            if (booked != null && booked.getClass().equals(facility.getClass())) {
                total += booking.getEndHour() - booking.getStartHour();
            }
        }
        return total;
    }

    public synchronized Booking deleteBooking(String bookingId) throws IOException {
        for (int i = 0; i < bookingCount; i++) {
            if (bookings[i].getBookingId().equals(bookingId)) {
                Booking removed = bookings[i];
                for (int j = i; j < bookingCount - 1; j++) {
                    bookings[j] = bookings[j + 1];
                }
                bookings[--bookingCount] = null;
                persistAll();
                return removed;
            }
        }
        throw new IllegalArgumentException("Unknown booking: " + bookingId);
    }

    public synchronized int releaseOverdueBookings() throws IOException {
        int confirmedCount = 0;
        for (int i = 0; i < bookingCount; i++) {
            Booking booking = bookings[i];
            if (!"CONFIRMED".equals(booking.getStatus())) {
                continue;
            }
            if (findStudentById(booking.getStudentId()) == null) {
                throw new IllegalStateException(
                        "Booking " + booking.getBookingId()
                                + " references missing student " + booking.getStudentId());
            }
            confirmedCount++;
        }
        if (historyCount + confirmedCount > MAX_CREDIT_HISTORY) {
            throw new IOException("Credit history capacity has been reached.");
        }

        int releasedCount = 0;
        for (int i = 0; i < bookingCount; i++) {
            Booking booking = bookings[i];
            if (!"CONFIRMED".equals(booking.getStatus())) {
                continue;
            }
            Student student = findStudentById(booking.getStudentId());
            booking.setStatus("CANCELLED_NO_SHOW");
            student.deductCredit(NO_SHOW_CREDIT_PENALTY);
            appendCreditHistory(
                    booking.getStudentId(),
                    -NO_SHOW_CREDIT_PENALTY,
                    "No-show penalty for booking " + booking.getBookingId()
                            + " (" + booking.getFacilityId() + ")");
            releasedCount++;
        }

        if (releasedCount > 0) {
            persistAll();
        }
        return releasedCount;
    }

    public synchronized String getSystemStatsJson() {
        String[] facilityIds = new String[bookingCount];
        int[] facilityCounts = new int[bookingCount];
        int usedFacilityCount = 0;
        int[] hourlyCounts = new int[24];
        int checkedInCount = 0;
        int noShowCount = 0;

        for (int i = 0; i < bookingCount; i++) {
            Booking booking = bookings[i];
            String status = booking.getStatus();
            if ("CANCELLED_NO_SHOW".equals(status) || "ABSENT".equals(status)) {
                noShowCount++;
                continue;
            }

            String facilityId = booking.getFacilityId();
            int facilityIndex = findStringIndex(
                    facilityIds, usedFacilityCount, facilityId);
            if (facilityIndex < 0) {
                facilityIndex = usedFacilityCount++;
                facilityIds[facilityIndex] = facilityId;
            }
            facilityCounts[facilityIndex]++;

            int firstHour = Math.max(0, booking.getStartHour());
            int lastHour = Math.min(24, booking.getEndHour());
            for (int hour = firstHour; hour < lastHour; hour++) {
                hourlyCounts[hour]++;
            }

            if ("CHECKED_IN".equals(status) || "PRESENT".equals(status)) {
                checkedInCount++;
            }
        }

        int peakHour = -1;
        int peakCount = 0;
        for (int hour = 0; hour < hourlyCounts.length; hour++) {
            if (hourlyCounts[hour] > peakCount) {
                peakHour = hour;
                peakCount = hourlyCounts[hour];
            }
        }

        double noShowPercentage = bookingCount == 0
                ? 0.0
                : noShowCount * 100.0 / bookingCount;
        double checkedInPercentage = bookingCount == 0
                ? 0.0
                : checkedInCount * 100.0 / bookingCount;

        StringBuilder json = new StringBuilder();
        json.append("{\"totalBookings\":").append(bookingCount)
                .append(",\"checkedInCount\":").append(checkedInCount)
                .append(",\"checkedInPercentage\":").append(checkedInPercentage)
                .append(",\"noShowCount\":").append(noShowCount)
                .append(",\"noShowPercentage\":").append(noShowPercentage)
                .append(",\"peakHour\":").append(peakHour)
                .append(",\"facilityUsage\":{");

        for (int i = 0; i < usedFacilityCount; i++) {
            if (i > 0) {
                json.append(',');
            }
            jsonString(json, facilityIds[i]);
            json.append(':').append(facilityCounts[i]);
        }
        return json.append("}}").toString();
    }

    public synchronized String getAiInsights() {
        String stats = getSystemStatsJson();
        String prompt = "Review these campus facility booking statistics and provide "
                + "a concise, practical insight for the administrator: " + stats;
        try {
            return AIHelper.ask(prompt);
        } catch (AIServiceException e) {
            return "AI insights unavailable. Current system statistics: " + stats;
        }
    }

    public synchronized String deleteCreditHistoryEntry(String studentId, int index) throws IOException {
        findStudentById(studentId);
        int entryIndex = -1;
        for (int i = 0; i < historyCount; i++) {
            if (!studentId.equals(historyStudentIds[i])) {
                continue;
            }
            entryIndex++;
            if (entryIndex == index) {
                for (int j = i; j < historyCount - 1; j++) {
                    historyStudentIds[j] = historyStudentIds[j + 1];
                    historyTimestamps[j] = historyTimestamps[j + 1];
                    historyDeltas[j] = historyDeltas[j + 1];
                    historyReasons[j] = historyReasons[j + 1];
                }
                historyCount--;
                historyStudentIds[historyCount] = null;
                historyTimestamps[historyCount] = null;
                historyReasons[historyCount] = null;
                persistAll();
                return getStudentDetailsJson(studentId);
            }
        }
        throw new IllegalArgumentException("Unknown credit history entry: " + index);
    }

    public synchronized String deleteCreditHistory(String studentId) throws IOException {
        findStudentById(studentId);
        int remaining = 0;
        for (int i = 0; i < historyCount; i++) {
            if (!studentId.equals(historyStudentIds[i])) {
                historyStudentIds[remaining] = historyStudentIds[i];
                historyTimestamps[remaining] = historyTimestamps[i];
                historyDeltas[remaining] = historyDeltas[i];
                historyReasons[remaining] = historyReasons[i];
                remaining++;
            }
        }
        for (int i = remaining; i < historyCount; i++) {
            historyStudentIds[i] = null;
            historyTimestamps[i] = null;
            historyDeltas[i] = 0;
            historyReasons[i] = null;
        }
        historyCount = remaining;
        persistAll();
        return getStudentDetailsJson(studentId);
    }

    /**
     * AI booking assistant: answers a student question using the current
     * facility list and booking statistics as context. Every request is
     * routed through AIHelper.ask; if the AI service is unavailable the
     * exception is caught here and a useful non-AI fallback is returned so
     * the rest of the application keeps working.
     */
    public synchronized String getBookingAssistantReply(String question) {
        String trimmed = question == null ? "" : question.trim();
        if (trimmed.isEmpty()) {
            throw new IllegalArgumentException("Question must not be empty.");
        }
        if (trimmed.length() > 1000) {
            trimmed = trimmed.substring(0, 1000);
        }

        StringBuilder context = new StringBuilder();
        context.append("You are the booking assistant of a campus facility booking system. ");
        context.append("Answer the student's question briefly and helpfully using this data. ");
        context.append("Facilities: ");
        Facility[] facilityList = getFacilities();
        for (int i = 0; i < facilityList.length; i++) {
            if (i > 0) {
                context.append("; ");
            }
            Facility facility = facilityList[i];
            context.append(facility.getFacilityId()).append(" ")
                    .append(facility.getName()).append(" (")
                    .append(facility.getFacilityType()).append(", capacity ")
                    .append(facility.getCapacity()).append(")");
        }
        context.append(". System statistics: ").append(getSystemStatsJson());
        context.append(" Student question: ").append(trimmed);

        try {
            return AIHelper.ask(context.toString());
        } catch (AIServiceException e) {
            return "The AI assistant is currently unavailable ("
                    + e.getMessage()
                    + "). You can still book facilities directly: discussion rooms "
                    + "allow 3 hours per day, sports courts 2 hours, and lab equipment "
                    + "4 hours. A credit score of 70 or above is required to book.";
        }
    }

    public synchronized Facility[] getFacilities() {
        Facility[] result = new Facility[facilityCount];
        for (int i = 0; i < facilityCount; i++) {
            result[i] = facilities[i];
        }
        return result;
    }

    public synchronized Booking[] getBookings() {
        Booking[] result = new Booking[bookingCount];
        for (int i = 0; i < bookingCount; i++) {
            result[i] = bookings[i];
        }
        return result;
    }

    public synchronized int getStudentCreditScore(String studentId) {
        Student student = findStudentById(studentId);
        if (student == null) {
            throw new IllegalArgumentException("Unknown student: " + studentId);
        }
        return student.getCreditScore();
    }

    public synchronized String getStudentDetailsJson(String studentId) {
        Student student = findStudentById(studentId);
        if (student == null) {
            throw new IllegalArgumentException("Unknown student: " + studentId);
        }

        StringBuilder json = new StringBuilder("{\"studentId\":");
        jsonString(json, student.getUserId());
        json.append(",\"name\":");
        jsonString(json, student.getName());
        json.append(",\"creditScore\":").append(student.getCreditScore())
                .append(",\"history\":[");
        boolean firstEntry = true;
        for (int i = 0; i < historyCount; i++) {
            if (!studentId.equals(historyStudentIds[i])) {
                continue;
            }
            if (!firstEntry) {
                json.append(',');
            }
            json.append("{\"timestamp\":");
            jsonString(json, historyTimestamps[i]);
            json.append(",\"delta\":").append(historyDeltas[i])
                    .append(",\"reason\":");
            jsonString(json, historyReasons[i]);
            json.append('}');
            firstEntry = false;
        }
        return json.append("]}").toString();
    }

    public synchronized String updateStudentCreditScore(
            String studentId, int newScore, String reason) throws IOException {
        Student student = findStudentById(studentId);
        if (student == null) {
            throw new IllegalArgumentException("Unknown student: " + studentId);
        }
        if (newScore < 0 || newScore > 100) {
            throw new IllegalArgumentException("Credit score must be between 0 and 100.");
        }
        if (reason == null) {
            throw new IllegalArgumentException("Adjustment reason must not be null.");
        }
        if (historyCount >= MAX_CREDIT_HISTORY) {
            throw new IOException("Credit history capacity has been reached.");
        }

        int delta = newScore - student.getCreditScore();
        if (delta > 0) {
            student.addCredit(delta);
        } else if (delta < 0) {
            student.deductCredit(-delta);
        }
        appendCreditHistory(studentId, delta, "Admin adjustment: " + reason);
        persistAll();
        return getStudentDetailsJson(studentId);
    }

    private void loadStoredData() throws IOException {
        Facility[] storedFacilities = storageManager.loadFacilities();
        Student[] storedStudents = storageManager.loadStudents();
        Booking[] storedBookings = storageManager.loadBookings();
        if (storedFacilities == null || storedStudents == null || storedBookings == null) {
            throw new IOException("Storage manager returned a null data array.");
        }
        if (storedFacilities.length > facilities.length
                || storedStudents.length > students.length
                || storedBookings.length > bookings.length) {
            throw new IOException("Stored data exceeds the system's fixed array capacity.");
        }

        for (int i = 0; i < storedFacilities.length; i++) {
            if (storedFacilities[i] == null) {
                throw new IOException("Stored facilities contain an empty array entry.");
            }
            facilities[facilityCount++] = storedFacilities[i];
        }
        for (int i = 0; i < storedStudents.length; i++) {
            if (storedStudents[i] == null) {
                throw new IOException("Stored students contain an empty array entry.");
            }
            students[studentCount++] = storedStudents[i];
        }
        for (int i = 0; i < storedBookings.length; i++) {
            if (storedBookings[i] == null) {
                throw new IOException("Stored bookings contain an empty array entry.");
            }
            bookings[bookingCount++] = storedBookings[i];
        }
        historyCount = storageManager.loadCreditHistory(
                historyStudentIds, historyTimestamps, historyDeltas, historyReasons);
    }

    private boolean addSeedDataIfMissing() throws IOException {
        boolean changed = false;
        for (int studentNumber = 1; studentNumber <= 999; studentNumber++) {
            String number = studentNumber < 10
                    ? "00" + studentNumber
                    : studentNumber < 100
                    ? "0" + studentNumber
                    : Integer.toString(studentNumber);
            String studentId = "S" + number;
            String name = "Student " + number;
            int creditScore = 100;
            if (findStudentById(studentId) == null) {
                addStudent(new Student(studentId, name, creditScore));
                changed = true;
            }
        }

        if (findFacilityById("F01") == null) {
            addFacility(new DiscussionRoom("F01", "Discussion Room 1", 6));
            changed = true;
        }
        if (findFacilityById("F02") == null) {
            addFacility(new DiscussionRoom("F02", "Discussion Room 2", 10));
            changed = true;
        }
        if (findFacilityById("F03") == null) {
            addFacility(new SportsCourt("F03", "Badminton Court 1", 4));
            changed = true;
        }
        if (findFacilityById("F04") == null) {
            addFacility(new SportsCourt("F04", "Badminton Court 2", 4));
            changed = true;
        }
        if (findFacilityById("F05") == null) {
            addFacility(new LabEquipment("F05", "Oscilloscope Workstation 1", 2));
            changed = true;
        }
        return changed;
    }

    private void addStudent(Student student) throws IOException {
        if (studentCount >= students.length) {
            throw new IOException("Student capacity has been reached.");
        }
        students[studentCount++] = student;
    }

    private void addFacility(Facility facility) throws IOException {
        if (facilityCount >= facilities.length) {
            throw new IOException("Facility capacity has been reached.");
        }
        facilities[facilityCount++] = facility;
    }

    private Student findStudentById(String studentId) {
        for (int i = 0; i < studentCount; i++) {
            if (Objects.equals(students[i].getUserId(), studentId)) {
                return students[i];
            }
        }
        return null;
    }

    private Facility findFacilityById(String facilityId) {
        for (int i = 0; i < facilityCount; i++) {
            if (Objects.equals(facilities[i].getFacilityId(), facilityId)) {
                return facilities[i];
            }
        }
        return null;
    }

    private Booking findBookingById(String bookingId) {
        for (int i = 0; i < bookingCount; i++) {
            if (Objects.equals(bookings[i].getBookingId(), bookingId)) {
                return bookings[i];
            }
        }
        return null;
    }

    private boolean hasOverlap(String facilityId, String date, int startHour, int endHour) {
        for (int i = 0; i < bookingCount; i++) {
            Booking booking = bookings[i];
            if (facilityId.equals(booking.getFacilityId())
                    && date.equals(booking.getDate())
                    && isOccupying(booking)
                    && startHour < booking.getEndHour()
                    && booking.getStartHour() < endHour) {
                return true;
            }
        }
        return false;
    }

    private String[] buildConflictMessage(
            Facility requestedFacility, String date, int startHour, int endHour) {
        Facility[] alternatives = findAvailableAlternatives(
                requestedFacility, date, startHour, endHour);
        String suggestion = alternativesDescription(alternatives);
        String fallback = "Time slot conflicts with an existing booking. " + suggestion;

        StringBuilder prompt = new StringBuilder();
        prompt.append("A campus facility booking conflicts. Facility: ")
                .append(requestedFacility.getName()).append(" (")
                .append(requestedFacility.getFacilityId()).append("), date ")
                .append(date).append(", time ")
                .append(startHour).append(":00-").append(endHour).append(":00. ");
        if (alternatives.length == 0) {
            prompt.append("There are no available same-type alternatives.");
        } else {
            prompt.append("Available same-type alternatives: ");
            for (int i = 0; i < alternatives.length; i++) {
                if (i > 0) {
                    prompt.append(", ");
                }
                prompt.append(alternatives[i].getFacilityId()).append(" (")
                        .append(alternatives[i].getName()).append(')');
            }
            prompt.append(". Recommend one in a friendly, concise sentence.");
        }

        try {
            String recommendation = AIHelper.ask(prompt.toString());
            return new String[] {
                    "Time slot conflicts. " + recommendation + " " + suggestion,
                    suggestion
            };
        } catch (AIServiceException e) {
            return new String[] {fallback, suggestion};
        }
    }

    private String alternativesDescription(Facility[] alternatives) {
        if (alternatives.length == 0) {
            return "No same-type alternative is available.";
        }
        StringBuilder message = new StringBuilder("Available same-type alternatives: ");
        for (int i = 0; i < alternatives.length; i++) {
            if (i > 0) {
                message.append(", ");
            }
            message.append(alternatives[i].getFacilityId()).append(" (")
                    .append(alternatives[i].getName()).append(')');
        }
        return message.toString();
    }

    private Facility[] findAvailableAlternatives(
            Facility requestedFacility, String date, int startHour, int endHour) {
        Facility[] candidates = new Facility[facilityCount];
        int candidateCount = 0;
        for (int i = 0; i < facilityCount; i++) {
            Facility candidate = facilities[i];
            if (!candidate.getFacilityId().equals(requestedFacility.getFacilityId())
                    && candidate.getClass().equals(requestedFacility.getClass())
                    && !hasOverlap(candidate.getFacilityId(), date, startHour, endHour)) {
                candidates[candidateCount++] = candidate;
            }
        }

        Facility[] alternatives = new Facility[candidateCount];
        for (int i = 0; i < candidateCount; i++) {
            alternatives[i] = candidates[i];
        }
        return alternatives;
    }

    private int findStringIndex(String[] values, int count, String value) {
        for (int i = 0; i < count; i++) {
            if (Objects.equals(values[i], value)) {
                return i;
            }
        }
        return -1;
    }

    private boolean isOccupying(Booking booking) {
        String status = booking.getStatus();
        return "CONFIRMED".equals(status) || "CHECKED_IN".equals(status)
                || "PRESENT".equals(status);
    }

    private String nextBookingId() {
        int largestId = 0;
        for (int i = 0; i < bookingCount; i++) {
            String id = bookings[i].getBookingId();
            if (id == null || !id.startsWith("BK") || id.length() <= 2) {
                continue;
            }

            int value = 0;
            boolean numericSuffix = true;
            for (int j = 2; j < id.length(); j++) {
                char digit = id.charAt(j);
                if (digit < '0' || digit > '9'
                        || value > (Integer.MAX_VALUE - (digit - '0')) / 10) {
                    numericSuffix = false;
                    break;
                }
                value = value * 10 + digit - '0';
            }
            if (numericSuffix && value > largestId) {
                largestId = value;
            }
        }
        if (largestId == Integer.MAX_VALUE) {
            throw new IllegalStateException("Booking ID sequence is exhausted.");
        }
        return "BK" + (largestId + 1);
    }

    private void persistAll() throws IOException {
        storageManager.saveFacilities(facilities, facilityCount);
        storageManager.saveStudents(students, studentCount);
        storageManager.saveBookings(bookings, bookingCount);
        storageManager.saveCreditHistory(
                historyStudentIds,
                historyTimestamps,
                historyDeltas,
                historyReasons,
                historyCount);
    }

    private void appendCreditHistory(String studentId, int delta, String reason)
            throws IOException {
        if (historyCount >= MAX_CREDIT_HISTORY) {
            throw new IOException("Credit history capacity has been reached.");
        }
        historyStudentIds[historyCount] = studentId;
        historyTimestamps[historyCount] = LocalDateTime.now().toString();
        historyDeltas[historyCount] = delta;
        historyReasons[historyCount] = reason;
        historyCount++;
    }

    private void jsonString(StringBuilder json, String value) {
        if (value == null) {
            json.append("null");
            return;
        }
        json.append('"');
        for (int i = 0; i < value.length(); i++) {
            char character = value.charAt(i);
            switch (character) {
                case '"':
                    json.append("\\\"");
                    break;
                case '\\':
                    json.append("\\\\");
                    break;
                case '\n':
                    json.append("\\n");
                    break;
                case '\r':
                    json.append("\\r");
                    break;
                case '\t':
                    json.append("\\t");
                    break;
                default:
                    if (character < 0x20) {
                        json.append("\\u");
                        String hex = Integer.toHexString(character);
                        for (int padding = hex.length(); padding < 4; padding++) {
                            json.append('0');
                        }
                        json.append(hex);
                    } else {
                        json.append(character);
                    }
            }
        }
        json.append('"');
    }
}
