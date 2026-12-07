/*
 * Click nbfs://nbhost/SystemFileSystem/Templates/Licenses/license-default.txt to change this license
 * Click nbfs://nbhost/SystemFileSystem/Templates/Classes/Class.java to edit this template
 */
package exception;

public class LowCreditScoreException extends Exception {
    private final int currentScore;
    private final int requiredScore;

    public LowCreditScoreException(String message, int currentScore, int requiredScore) {
        super(message);
        this.currentScore = currentScore;
        this.requiredScore = requiredScore;
    }

    public int getCurrentScore() {
        return currentScore;
    }

    public int getRequiredScore() {
        return requiredScore;
    }
}