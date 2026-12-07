package service;

import exception.AIServiceException;
import exception.LowCreditScoreException;
import exception.SlotConflictException;
import model.Bookable;
import model.Booking;
import model.DiscussionRoom;
import model.Facility;
import model.SportsCourt;
import model.Student;
import storage.FileStorageManager;

import java.io.IOException;
import java.util.Objects;

public class BookingManager {
    private static final int NO_SHOW_CREDIT_PENALTY = 15;
    private static final int MAX_FACILITIES = 50;
    private static final int MAX_STUDENTS = 200;
    private static final int MAX_BOOKINGS = 500;

    private final Facility[] facilities = new Facility[MAX_FACILITIES];
    private int facilityCount = 0;
    private final Student[] students = new Student[MAX_STUDENTS];
    private int studentCount = 0;
    private final Booking[] bookings = new Booking[MAX_BOOKINGS];
    private int bookingCount = 0;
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
        if (bookingCount >= bookings.length) {
            throw new IllegalStateException("Booking capacity has been reached.");
        }

        int durationHours = endHour - startHour;
        ((Bookable) facility).validateBookingRules(student, durationHours, groupSize);

        if (hasOverlap(facilityId, date, startHour, endHour)) {
            throw new SlotConflictException(
                    buildConflictMessage(facility, date, startHour, endHour));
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

    public synchronized int releaseOverdueBookings() throws IOException {
        for (int i = 0; i < bookingCount; i++) {
            Booking booking = bookings[i];
            if ("CONFIRMED".equals(booking.getStatus())
                    && findStudentById(booking.getStudentId()) == null) {
                throw new IllegalStateException(
                        "Booking " + booking.getBookingId()
                                + " references missing student " + booking.getStudentId());
            }
        }

        int releasedCount = 0;
        for (int i = 0; i < bookingCount; i++) {
            Booking booking = bookings[i];
            if (!"CONFIRMED".equals(booking.getStatus())) {
                continue;
            }
            Student student = findStudentById(booking.getStudentId());
            booking.setStatus("CANCELLED_NO_SHOW");
            student.setCreditScore(Math.max(
                    0, student.getCreditScore() - NO_SHOW_CREDIT_PENALTY));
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
            if ("CANCELLED_NO_SHOW".equals(booking.getStatus())) {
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

            if ("CHECKED_IN".equals(booking.getStatus())) {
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
    }

    private boolean addSeedDataIfMissing() throws IOException {
        boolean changed = false;
        if (findStudentById("S001") == null) {
            addStudent(new Student("S001", "Chong", 100));
            changed = true;
        }
        if (findStudentById("S002") == null) {
            addStudent(new Student("S002", "Ren Kit", 55));
            changed = true;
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
            if (Objects.equals(students[i].getId(), studentId)) {
                return students[i];
            }
        }
        return null;
    }

    private Facility findFacilityById(String facilityId) {
        for (int i = 0; i < facilityCount; i++) {
            if (Objects.equals(facilities[i].getId(), facilityId)) {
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

    private String buildConflictMessage(
            Facility requestedFacility, String date, int startHour, int endHour) {
        Facility[] alternatives = findAvailableAlternatives(
                requestedFacility, date, startHour, endHour);
        String fallback = deterministicConflictMessage(alternatives);

        StringBuilder prompt = new StringBuilder();
        prompt.append("A campus facility booking conflicts. Facility: ")
                .append(requestedFacility.getName()).append(" (")
                .append(requestedFacility.getId()).append("), date ")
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
                prompt.append(alternatives[i].getId()).append(" (")
                        .append(alternatives[i].getName()).append(')');
            }
            prompt.append(". Recommend one in a friendly, concise sentence.");
        }

        try {
            return AIHelper.ask(prompt.toString())
                    + " " + alternativesDescription(alternatives);
        } catch (AIServiceException e) {
            return fallback;
        }
    }

    private String deterministicConflictMessage(Facility[] alternatives) {
        return "Time slot conflicts with an existing booking. "
                + alternativesDescription(alternatives);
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
            message.append(alternatives[i].getId()).append(" (")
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
            if (!candidate.getId().equals(requestedFacility.getId())
                    && candidate.getClass().equals(requestedFacility.getClass())
                    && !hasOverlap(candidate.getId(), date, startHour, endHour)) {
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
        return "CONFIRMED".equals(status) || "CHECKED_IN".equals(status);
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
