/*
 * Click nbfs://nbhost/SystemFileSystem/Templates/Licenses/license-default.txt to change this license
 * Click nbfs://nbhost/SystemFileSystem/Templates/Classes/Class.java to edit this template
 */
package model;

public class SportsCourt extends Facility {
    public SportsCourt(String facilityId, String name, int capacity) {
        super(facilityId, name, capacity);
    }

    @Override
    public boolean validateBookingRules(int durationHours, int groupSize) {
        return durationHours >= 1 && durationHours <= 2 && groupSize <= getCapacity();
    }

    @Override
    public String getFacilityType() {
        return "SPORTS_COURT";
    }

    @Override
    public int getRequiredMinCredit() {
        return 70;
    }
}