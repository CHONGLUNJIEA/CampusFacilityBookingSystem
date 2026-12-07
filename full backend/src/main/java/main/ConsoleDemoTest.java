package main;

import exception.LowCreditScoreException;
import exception.SlotConflictException;
import model.Booking;
import model.Facility;
import model.Student;
import service.BookingManager;
import storage.FileStorageManager;

import java.io.IOException;
import java.time.LocalDate;

public class ConsoleDemoTest {
    public static void main(String[] args)
            throws IOException, LowCreditScoreException, SlotConflictException {
        BookingManager manager = new BookingManager(new DemoStorageManager());
        String testDate = LocalDate.now().plusDays(1).toString();

        System.out.println("=== Smart Campus Booking System: Console Demo ===");
        System.out.println("Test date: " + testDate);

        System.out.println("\n[1] Successful booking");
        System.out.println("Input: studentId=S001, facilityId=F01, "
                + "date=" + testDate + ", startHour=9, endHour=11, groupSize=4");
        Booking firstBooking = manager.createBooking(
                "S001", "F01", testDate, 9, 11, 4);
        System.out.println("Output: Booking confirmed, bookingId="
                + firstBooking.getBookingId() + ", status=" + firstBooking.getStatus());

        System.out.println("\n[2] Time conflict and alternative recommendation");
        System.out.println("Input: studentId=S003, facilityId=F01, "
                + "date=" + testDate + ", startHour=9, endHour=11, groupSize=4");
        try {
            manager.createBooking("S003", "F01", testDate, 9, 11, 4);
            throw new IllegalStateException("Expected a slot conflict, but the booking succeeded.");
        } catch (SlotConflictException e) {
            System.out.println("Output: Caught SlotConflictException: " + e.getMessage());
            if (!e.getMessage().contains("F02")) {
                throw new IllegalStateException(
                        "Conflict response did not recommend the available F02 facility.", e);
            }
        }

        System.out.println("\n[3] Low-credit booking blocked");
        manager.updateStudentCreditScore(
                "S002", 55, "Test low-credit threshold");
        System.out.println("Input: studentId=S002, facilityId=F03, "
                + "date=" + testDate + ", startHour=9, endHour=11, groupSize=2");
        System.out.println("Prepared S002 with credit score 55 for the threshold test.");
        try {
            manager.createBooking("S002", "F03", testDate, 9, 11, 2);
            throw new IllegalStateException(
                    "Expected a low-credit rejection, but the booking succeeded.");
        } catch (LowCreditScoreException e) {
            System.out.println("Output: Caught LowCreditScoreException: " + e.getMessage());
        } catch (SlotConflictException e) {
            throw new IllegalStateException(
                    "Expected a low-credit rejection, but encountered a slot conflict.", e);
        }

        System.out.println("\n[4] Check-in for the first booking");
        System.out.println("Input: bookingId=" + firstBooking.getBookingId()
                + ", studentId=S001");
        Booking checkedInBooking = manager.checkInBooking(
                firstBooking.getBookingId(), "S001");
        System.out.println("Output: Check-in successful, status="
                + checkedInBooking.getStatus());

        System.out.println("\n[5] Release a booking as no-show");
        System.out.println("Input: create S001 booking at F01, "
                + testDate + " 14:00-16:00, then release overdue bookings");
        int creditBefore = manager.getStudentCreditScore("S001");
        Booking noShowBooking = manager.createBooking(
                "S001", "F01", testDate, 14, 16, 4);
        int releasedCount = manager.releaseOverdueBookings();
        int creditAfter = manager.getStudentCreditScore("S001");
        String noShowStatus = findBookingStatus(manager, noShowBooking.getBookingId());
        System.out.println("Output: releasedCount=" + releasedCount
                + ", bookingId=" + noShowBooking.getBookingId()
                + ", status=" + noShowStatus);
        System.out.println("Credit score: " + creditBefore + " -> " + creditAfter
                + " (deducted " + (creditBefore - creditAfter) + ")");
        if (!"CANCELLED_NO_SHOW".equals(noShowStatus)
                || creditAfter != Math.max(0, creditBefore - 15)) {
            throw new IllegalStateException(
                    "No-show release did not update status and apply the credit penalty.");
        }

        System.out.println("\n[6] Final system statistics");
        System.out.println("Output: " + manager.getSystemStatsJson());

        System.out.println("\n[7] Credit history and admin adjustment");
        String studentDetails = manager.getStudentDetailsJson("S001");
        if (!studentDetails.contains("\"delta\":-15")
                || !studentDetails.contains(noShowBooking.getBookingId())) {
            throw new IllegalStateException(
                    "S001 details do not contain the no-show credit history.");
        }
        System.out.println("S001 credit history verified: " + studentDetails);
        String updatedStudent = manager.updateStudentCreditScore(
                "S002", 85, "Appeal approved");
        if (manager.getStudentCreditScore("S002") != 85) {
            throw new IllegalStateException(
                    "Admin credit adjustment did not update S002's score.");
        }
        System.out.println("S002 credit score updated to 85: " + updatedStudent);
    }

    private static String findBookingStatus(BookingManager manager, String bookingId) {
        Booking[] bookings = manager.getBookings();
        for (int i = 0; i < bookings.length; i++) {
            if (bookingId.equals(bookings[i].getBookingId())) {
                return bookings[i].getStatus();
            }
        }
        throw new IllegalStateException("Booking not found after creation: " + bookingId);
    }

    private static final class DemoStorageManager extends FileStorageManager {
        private final Facility[] facilities = new Facility[50];
        private int facilityCount;
        private final Student[] students = new Student[1000];
        private int studentCount;
        private final Booking[] bookings = new Booking[500];
        private int bookingCount;
        private final String[] historyStudentIds = new String[2000];
        private final String[] historyTimestamps = new String[2000];
        private final int[] historyDeltas = new int[2000];
        private final String[] historyReasons = new String[2000];
        private int historyCount;

        private DemoStorageManager() throws IOException {
            students[studentCount++] = new Student("S003", "Student 003", 100);
        }

        @Override
        public Facility[] loadFacilities() {
            Facility[] result = new Facility[facilityCount];
            for (int i = 0; i < facilityCount; i++) {
                result[i] = facilities[i];
            }
            return result;
        }

        @Override
        public Student[] loadStudents() {
            Student[] result = new Student[studentCount];
            for (int i = 0; i < studentCount; i++) {
                result[i] = students[i];
            }
            return result;
        }

        @Override
        public Booking[] loadBookings() {
            Booking[] result = new Booking[bookingCount];
            for (int i = 0; i < bookingCount; i++) {
                result[i] = bookings[i];
            }
            return result;
        }

        @Override
        public int loadCreditHistory(
                String[] studentIds,
                String[] timestamps,
                int[] deltas,
                String[] reasons) {
            for (int i = 0; i < historyCount; i++) {
                studentIds[i] = historyStudentIds[i];
                timestamps[i] = historyTimestamps[i];
                deltas[i] = historyDeltas[i];
                reasons[i] = historyReasons[i];
            }
            return historyCount;
        }

        @Override
        public void saveCreditHistory(
                String[] studentIds,
                String[] timestamps,
                int[] deltas,
                String[] reasons,
                int count) {
            historyCount = Math.min(count, 2000);
            for (int i = 0; i < historyCount; i++) {
                historyStudentIds[i] = studentIds[i];
                historyTimestamps[i] = timestamps[i];
                historyDeltas[i] = deltas[i];
                historyReasons[i] = reasons[i];
            }
        }

        @Override
        public void saveFacilities(Facility[] savedFacilities, int savedCount) {
            facilityCount = Math.min(savedCount, facilities.length);
            for (int i = 0; i < facilityCount; i++) {
                facilities[i] = savedFacilities[i];
            }
            for (int i = facilityCount; i < facilities.length; i++) {
                facilities[i] = null;
            }
        }

        @Override
        public void saveStudents(Student[] savedStudents, int savedCount) {
            studentCount = Math.min(savedCount, students.length);
            for (int i = 0; i < studentCount; i++) {
                students[i] = savedStudents[i];
            }
            for (int i = studentCount; i < students.length; i++) {
                students[i] = null;
            }
        }

        @Override
        public void saveBookings(Booking[] savedBookings, int savedCount) {
            bookingCount = Math.min(savedCount, bookings.length);
            for (int i = 0; i < bookingCount; i++) {
                bookings[i] = savedBookings[i];
            }
            for (int i = bookingCount; i < bookings.length; i++) {
                bookings[i] = null;
            }
        }
    }
}
