/*
 * Click nbfs://nbhost/SystemFileSystem/Templates/Licenses/license-default.txt to change this license
 * Click nbfs://nbhost/SystemFileSystem/Templates/Classes/Class.java to edit this template
 */
package model;

public abstract class Facility implements Bookable {
    private String facilityId;
    private String name;
    private int capacity;

    public Facility(String facilityId, String name, int capacity) {
        this.facilityId = facilityId;
        this.name = name;
        setCapacity(capacity);
    }

    public void setCapacity(int capacity) {
        if (capacity <= 0) {
            throw new IllegalArgumentException("Capacity must be greater than 0.");
        }
        this.capacity = capacity;
    }

    public String getFacilityId() { return facilityId; }
    public String getName() { return name; }
    public int getCapacity() { return capacity; }

    // Polymorphic method: each facility type sets its own credit requirement
    public abstract int getRequiredMinCredit();

    public String toCsvRow() {
        return csvField(getFacilityType()) + "," + csvField(facilityId) + ","
                + csvField(name) + "," + capacity;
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