package storage;

import model.Booking;
import model.DiscussionRoom;
import model.Facility;
import model.LabEquipment;
import model.SportsCourt;
import model.Student;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.File;
import java.io.FileReader;
import java.io.FileWriter;
import java.io.IOException;

public class FileStorageManager {
    private static final String DATA_DIR = "data";
    private static final String FACILITY_FILE =
            DATA_DIR + File.separator + "facilities.txt";
    private static final String BOOKING_FILE =
            DATA_DIR + File.separator + "bookings.txt";
    private static final String STUDENT_FILE =
            DATA_DIR + File.separator + "students.txt";
    private static final String CREDIT_HISTORY_FILE =
            DATA_DIR + File.separator + "credit_history.txt";
    private static final int MAX_FACILITIES = 50;
    private static final int MAX_STUDENTS = 1000;
    private static final int MAX_BOOKINGS = 500;
    private static final int MAX_CREDIT_HISTORY = 2000;

    public FileStorageManager() throws IOException {
        File directory = new File(DATA_DIR);
        if (!directory.exists() && !directory.mkdirs()) {
            throw new IOException("Unable to create data directory: " + directory);
        }
        if (!directory.isDirectory()) {
            throw new IOException("Data path is not a directory: " + directory);
        }
    }

    public void saveFacilities(Facility[] facilities, int facilityCount)
            throws IOException {
        validateArray(facilities, facilityCount, MAX_FACILITIES, "facilities");
        try (BufferedWriter writer = new BufferedWriter(new FileWriter(FACILITY_FILE))) {
            for (int i = 0; i < facilityCount; i++) {
                writer.write(facilities[i].toCsvRow());
                writer.newLine();
            }
        }
    }

    public Facility[] loadFacilities() throws IOException {
        Facility[] facilities = new Facility[MAX_FACILITIES];
        int count = 0;
        File file = new File(FACILITY_FILE);
        if (!file.exists()) {
            return new Facility[0];
        }

        try (BufferedReader reader = new BufferedReader(new FileReader(file))) {
            String line;
            int lineNumber = 0;
            while ((line = reader.readLine()) != null) {
                lineNumber++;
                if (line.trim().isEmpty()) {
                    continue;
                }
                if (count == facilities.length) {
                    throw new IOException("Facility file exceeds capacity of "
                            + facilities.length + " rows.");
                }
                String[] fields = parseCsvRow(line, FACILITY_FILE, lineNumber);
                if (fields.length != 4) {
                    throw invalidRow(FACILITY_FILE, lineNumber, "expected 4 fields");
                }
                int capacity = parseInteger(fields[3], FACILITY_FILE, lineNumber);
                if ("SPORTS_COURT".equals(fields[0])) {
                    facilities[count] = new SportsCourt(fields[1], fields[2], capacity);
                } else if ("LAB_EQUIPMENT".equals(fields[0])) {
                    facilities[count] = new LabEquipment(fields[1], fields[2], capacity);
                } else if ("DISCUSSION_ROOM".equals(fields[0])) {
                    facilities[count] = new DiscussionRoom(fields[1], fields[2], capacity);
                } else {
                    throw invalidRow(FACILITY_FILE, lineNumber,
                            "unknown facility type: " + fields[0]);
                }
                count++;
            }
        }
        return copyFacilities(facilities, count);
    }

    public void saveBookings(Booking[] bookings, int bookingCount) throws IOException {
        validateArray(bookings, bookingCount, MAX_BOOKINGS, "bookings");
        try (BufferedWriter writer = new BufferedWriter(new FileWriter(BOOKING_FILE))) {
            for (int i = 0; i < bookingCount; i++) {
                writer.write(bookings[i].toCsvRow());
                writer.newLine();
            }
        }
    }

    public Booking[] loadBookings() throws IOException {
        Booking[] bookings = new Booking[MAX_BOOKINGS];
        int count = 0;
        File file = new File(BOOKING_FILE);
        if (!file.exists()) {
            return new Booking[0];
        }

        try (BufferedReader reader = new BufferedReader(new FileReader(file))) {
            String line;
            int lineNumber = 0;
            while ((line = reader.readLine()) != null) {
                lineNumber++;
                if (line.trim().isEmpty()) {
                    continue;
                }
                if (count == bookings.length) {
                    throw new IOException("Booking file exceeds capacity of "
                            + bookings.length + " rows.");
                }
                String[] fields = parseCsvRow(line, BOOKING_FILE, lineNumber);
                if (fields.length != 7 && fields.length != 8 && fields.length != 9) {
                    throw invalidRow(BOOKING_FILE, lineNumber,
                            "expected 7, 8, or 9 fields");
                }

                int groupSize = fields.length >= 8
                        ? parseInteger(fields[6], BOOKING_FILE, lineNumber)
                        : 1;
                String status = fields.length >= 8 ? fields[7] : fields[6];
                String leaveTime = fields.length == 9 ? fields[8] : "";
                Booking booking = new Booking(
                        fields[0],
                        fields[1],
                        fields[2],
                        fields[3],
                        parseInteger(fields[4], BOOKING_FILE, lineNumber),
                        parseInteger(fields[5], BOOKING_FILE, lineNumber),
                        groupSize,
                        status);
                if (!leaveTime.isEmpty()) {
                    booking.setLeaveTime(leaveTime);
                }
                bookings[count++] = booking;
            }
        }
        return copyBookings(bookings, count);
    }

    public void saveStudents(Student[] students, int studentCount) throws IOException {
        validateArray(students, studentCount, MAX_STUDENTS, "students");
        try (BufferedWriter writer = new BufferedWriter(new FileWriter(STUDENT_FILE))) {
            for (int i = 0; i < studentCount; i++) {
                writer.write(students[i].toCsvRow());
                writer.newLine();
            }
        }
    }

    public Student[] loadStudents() throws IOException {
        Student[] students = new Student[MAX_STUDENTS];
        int count = 0;
        File file = new File(STUDENT_FILE);
        if (!file.exists()) {
            return new Student[0];
        }

        try (BufferedReader reader = new BufferedReader(new FileReader(file))) {
            String line;
            int lineNumber = 0;
            while ((line = reader.readLine()) != null) {
                lineNumber++;
                if (line.trim().isEmpty()) {
                    continue;
                }
                if (count == students.length) {
                    throw new IOException("Student file exceeds capacity of "
                            + students.length + " rows.");
                }
                String[] fields = parseCsvRow(line, STUDENT_FILE, lineNumber);
                if (fields.length != 3) {
                    throw invalidRow(STUDENT_FILE, lineNumber, "expected 3 fields");
                }
                students[count++] = new Student(
                        fields[0],
                        fields[1],
                        parseInteger(fields[2], STUDENT_FILE, lineNumber));
            }
        }
        return copyStudents(students, count);
    }

    public int loadCreditHistory(
            String[] studentIds,
            String[] timestamps,
            int[] deltas,
            String[] reasons
    ) throws IOException {
        validateCreditHistoryArrays(studentIds, timestamps, deltas, reasons);
        File file = new File(CREDIT_HISTORY_FILE);
        if (!file.exists()) {
            return 0;
        }

        int count = 0;
        try (BufferedReader reader = new BufferedReader(new FileReader(file))) {
            String line;
            int lineNumber = 0;
            while ((line = reader.readLine()) != null) {
                lineNumber++;
                if (line.trim().isEmpty()) {
                    continue;
                }
                if (count >= MAX_CREDIT_HISTORY) {
                    throw new IOException("Credit history file exceeds capacity of "
                            + MAX_CREDIT_HISTORY + " rows.");
                }
                String[] fields = parseCreditHistoryRow(line, lineNumber);
                studentIds[count] = fields[0];
                timestamps[count] = fields[1];
                deltas[count] = parseInteger(fields[2], CREDIT_HISTORY_FILE, lineNumber);
                reasons[count] = fields[3];
                count++;
            }
        }
        return count;
    }

    public void saveCreditHistory(
            String[] studentIds,
            String[] timestamps,
            int[] deltas,
            String[] reasons,
            int historyCount
    ) throws IOException {
        validateCreditHistoryArrays(studentIds, timestamps, deltas, reasons);
        if (historyCount < 0 || historyCount > MAX_CREDIT_HISTORY) {
            throw new IOException("Invalid credit history item count.");
        }
        try (BufferedWriter writer =
                     new BufferedWriter(new FileWriter(CREDIT_HISTORY_FILE))) {
            for (int i = 0; i < historyCount; i++) {
                if (studentIds[i] == null || timestamps[i] == null || reasons[i] == null) {
                    throw new IOException(
                            "Credit history contains an empty field at row " + (i + 1));
                }
                writer.write(escapeHistoryField(studentIds[i]));
                writer.write('|');
                writer.write(escapeHistoryField(timestamps[i]));
                writer.write('|');
                writer.write(Integer.toString(deltas[i]));
                writer.write('|');
                writer.write(escapeHistoryField(reasons[i]));
                writer.newLine();
            }
        }
    }

    private void validateCreditHistoryArrays(
            String[] studentIds, String[] timestamps, int[] deltas, String[] reasons)
            throws IOException {
        if (studentIds == null || timestamps == null || deltas == null || reasons == null
                || studentIds.length < MAX_CREDIT_HISTORY
                || timestamps.length < MAX_CREDIT_HISTORY
                || deltas.length < MAX_CREDIT_HISTORY
                || reasons.length < MAX_CREDIT_HISTORY) {
            throw new IOException("Credit history arrays must have capacity of "
                    + MAX_CREDIT_HISTORY + ".");
        }
    }

    private String[] parseCreditHistoryRow(String line, int lineNumber)
            throws IOException {
        String[] fields = new String[4];
        int fieldCount = 0;
        StringBuilder field = new StringBuilder();
        boolean escaped = false;
        for (int i = 0; i < line.length(); i++) {
            char character = line.charAt(i);
            if (escaped) {
                if (character == 'n') {
                    field.append('\n');
                } else if (character == 'r') {
                    field.append('\r');
                } else if (character == '|' || character == '\\') {
                    field.append(character);
                } else {
                    throw invalidRow(CREDIT_HISTORY_FILE, lineNumber,
                            "invalid escape sequence");
                }
                escaped = false;
            } else if (character == '\\') {
                escaped = true;
            } else if (character == '|') {
                if (fieldCount >= fields.length - 1) {
                    throw invalidRow(CREDIT_HISTORY_FILE, lineNumber,
                            "expected 4 fields");
                }
                fields[fieldCount++] = field.toString();
                field.setLength(0);
            } else {
                field.append(character);
            }
        }
        if (escaped) {
            throw invalidRow(CREDIT_HISTORY_FILE, lineNumber,
                    "unfinished escape sequence");
        }
        if (fieldCount != fields.length - 1) {
            throw invalidRow(CREDIT_HISTORY_FILE, lineNumber, "expected 4 fields");
        }
        fields[fieldCount] = field.toString();
        return fields;
    }

    private String escapeHistoryField(String value) {
        StringBuilder escaped = new StringBuilder();
        for (int i = 0; i < value.length(); i++) {
            char character = value.charAt(i);
            if (character == '\\') {
                escaped.append("\\\\");
            } else if (character == '|') {
                escaped.append("\\|");
            } else if (character == '\n') {
                escaped.append("\\n");
            } else if (character == '\r') {
                escaped.append("\\r");
            } else {
                escaped.append(character);
            }
        }
        return escaped.toString();
    }

    private void validateArray(Object[] values, int count, int maxCount, String name)
            throws IOException {
        if (values == null || count < 0 || count > values.length || count > maxCount) {
            throw new IOException("Invalid " + name + " array or item count.");
        }
        for (int i = 0; i < count; i++) {
            if (values[i] == null) {
                throw new IOException(name + " array contains an empty entry at " + i);
            }
        }
    }

    private String[] parseCsvRow(String line, String fileName, int lineNumber)
            throws IOException {
        String[] fields = new String[line.length() + 1];
        int fieldCount = 0;
        StringBuilder field = new StringBuilder();
        boolean quoted = false;
        boolean quoteClosed = false;

        for (int i = 0; i < line.length(); i++) {
            char character = line.charAt(i);
            if (quoted) {
                if (character == '"') {
                    if (i + 1 < line.length() && line.charAt(i + 1) == '"') {
                        field.append('"');
                        i++;
                    } else {
                        quoted = false;
                        quoteClosed = true;
                    }
                } else {
                    field.append(character);
                }
            } else if (character == ',') {
                fields[fieldCount++] = field.toString();
                field.setLength(0);
                quoteClosed = false;
            } else if (quoteClosed) {
                if (character != ' ' && character != '\t') {
                    throw invalidRow(fileName, lineNumber,
                            "unexpected text after quoted field");
                }
            } else if (character == '"' && field.length() == 0) {
                quoted = true;
            } else {
                field.append(character);
            }
        }

        if (quoted) {
            throw invalidRow(fileName, lineNumber, "unterminated quoted field");
        }
        fields[fieldCount++] = field.toString();
        String[] result = new String[fieldCount];
        for (int i = 0; i < fieldCount; i++) {
            result[i] = fields[i];
        }
        return result;
    }

    private int parseInteger(String value, String fileName, int lineNumber)
            throws IOException {
        try {
            return Integer.parseInt(value);
        } catch (NumberFormatException e) {
            throw new IOException(fileName + ":" + lineNumber
                    + " contains an invalid integer: " + value, e);
        }
    }

    private IOException invalidRow(String fileName, int lineNumber, String detail) {
        return new IOException(fileName + ":" + lineNumber + " " + detail + ".");
    }

    private Facility[] copyFacilities(Facility[] source, int count) {
        Facility[] result = new Facility[count];
        for (int i = 0; i < count; i++) {
            result[i] = source[i];
        }
        return result;
    }

    private Student[] copyStudents(Student[] source, int count) {
        Student[] result = new Student[count];
        for (int i = 0; i < count; i++) {
            result[i] = source[i];
        }
        return result;
    }

    private Booking[] copyBookings(Booking[] source, int count) {
        Booking[] result = new Booking[count];
        for (int i = 0; i < count; i++) {
            result[i] = source[i];
        }
        return result;
    }
}
