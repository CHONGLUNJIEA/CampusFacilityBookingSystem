/*
 * Click nbfs://nbhost/SystemFileSystem/Templates/Licenses/license-default.txt to change this license
 * Click nbfs://nbhost/SystemFileSystem/Templates/Classes/Class.java to edit this template
 */
package model;

public class Booking {
    private String bookingId;
    private String studentId;
    private String facilityId;
    private String date;
    private int startHour;
    private int endHour;
    private int groupSize;
    private String status;
    private String leaveTime;

    public Booking(String bookingId, String studentId, String facilityId,
                   String date, int startHour, int endHour, String status) {
        this(bookingId, studentId, facilityId, date, startHour, endHour, 1, status);
    }

    public Booking(String bookingId, String studentId, String facilityId,
                   String date, int startHour, int endHour, int groupSize, String status) {
        this.bookingId = bookingId;
        this.studentId = studentId;
        this.facilityId = facilityId;
        this.date = date;
        this.startHour = startHour;
        this.endHour = endHour;
        this.groupSize = groupSize;
        this.status = status;
    }

    public String getBookingId() { return bookingId; }
    public String getStudentId() { return studentId; }
    public String getFacilityId() { return facilityId; }
    public String getDate() { return date; }
    public int getStartHour() { return startHour; }
    public int getEndHour() { return endHour; }
    public int getGroupSize() { return groupSize; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public String getLeaveTime() { return leaveTime; }
    public void setLeaveTime(String leaveTime) { this.leaveTime = leaveTime; }

    public String toCsvRow() {
        return csvField(bookingId) + "," + csvField(studentId) + ","
                + csvField(facilityId) + "," + csvField(date) + ","
                + startHour + "," + endHour + "," + groupSize + ","
                + csvField(status) + ","
                + csvField(leaveTime == null ? "" : leaveTime);
    }

    public String toJson() {
        return String.format(
            "{\"bookingId\":\"%s\",\"studentId\":\"%s\",\"facilityId\":\"%s\",\"date\":\"%s\",\"startHour\":%d,\"endHour\":%d,\"groupSize\":%d,\"status\":\"%s\",\"leaveTime\":\"%s\"}",
            bookingId, studentId, facilityId, date, startHour, endHour, groupSize, status,
            leaveTime == null ? "" : leaveTime
        );
    }

    private String csvField(String value) {
        StringBuilder field = new StringBuilder("\"");
        for (int i = 0; i < value.length(); i++) {
            char character = value.charAt(i);
            if (character == '"') {
                field.append("\"\"");
            } else {
                field.append(character);
            }
        }
        return field.append('"').toString();
    }
}