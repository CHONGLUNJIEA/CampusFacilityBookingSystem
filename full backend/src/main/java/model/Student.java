/*
 * Click nbfs://nbhost/SystemFileSystem/Templates/Licenses/license-default.txt to change this license
 * Click nbfs://nbhost/SystemFileSystem/Templates/Classes/Class.java to edit this template
 */
package model;

public class Student extends User {
    private int creditScore;

    public Student(String userId, String name, int creditScore) {
        super(userId, name);
        this.creditScore = creditScore;
    }

    public int getCreditScore() { return creditScore; }

    public void deductCredit(int points) {
        this.creditScore = Math.max(0, this.creditScore - points);
    }

    public void addCredit(int points) {
        this.creditScore = Math.min(100, this.creditScore + points);
    }

    @Override
    public String getRole() {
        return "STUDENT";
    }

    public String toCsvRow() {
        return csvField(getUserId()) + "," + csvField(getName()) + "," + creditScore;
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