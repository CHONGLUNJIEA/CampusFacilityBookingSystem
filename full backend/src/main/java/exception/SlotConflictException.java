/*
 * Click nbfs://nbhost/SystemFileSystem/Templates/Licenses/license-default.txt to change this license
 * Click nbfs://nbhost/SystemFileSystem/Templates/Classes/Class.java to edit this template
 */
package exception;

public class SlotConflictException extends Exception {
    private final String alternativeSuggestion;

    public SlotConflictException(String message, String alternativeSuggestion) {
        super(message);
        this.alternativeSuggestion = alternativeSuggestion;
    }

    public String getAlternativeSuggestion() {
        return alternativeSuggestion;
    }
}