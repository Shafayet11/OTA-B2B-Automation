package com.takeoff.pages;

import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.PlaywrightException;
import com.microsoft.playwright.options.WaitForSelectorState;

/**
 * The B2B login form lives directly on the homepage ("/"), inside a card
 * titled "Already Using Takeoff Travel?". Locators confirmed against the
 * live site.
 */
public class LoginPage extends BasePage {

    private final Locator emailInput;
    private final Locator passwordInput;
    private final Locator loginButton;
    private final Locator errorMessage;

    public LoginPage(Page page) {
        super(page);
        this.emailInput = page.locator("#email");
        this.passwordInput = page.locator("#password");
        this.loginButton = page.locator("button[type='submit']");
        this.errorMessage = page.locator("p.text-destructive");
    }

    /**
     * Fills and submits the login form, retrying if it doesn't go through.
     * {@code fill()} can race the form's hydration right after navigating
     * here - the inputs visibly hold the typed text (it's really in the DOM,
     * {@code inputValue()} agrees), but if React hadn't finished attaching
     * its own change handler yet, its controlled state stays empty, so
     * submitting shows "Email/Password is required" instead of logging in
     * (confirmed by exploration: reproduced consistently navigating straight
     * to the homepage and logging in right away). Re-filling and resubmitting
     * after a short wait is what actually recovers from this - the DOM value
     * alone isn't a reliable enough signal to check instead.
     */
    public void login(String email, String password) {
        for (int attempt = 0; attempt < 4; attempt++) {
            emailInput.fill(email);
            passwordInput.fill(password);
            loginButton.click();
            page.waitForTimeout(1500);
            if (page.getByText("is required").count() == 0) {
                return;
            }
            page.waitForTimeout(1500);
        }
    }

    /** Login failure re-renders the page asynchronously, so wait for the message rather than checking immediately. */
    public boolean isDisplayed() {
        try {
            errorMessage.waitFor(new Locator.WaitForOptions().setState(WaitForSelectorState.VISIBLE).setTimeout(5000));
            return true;
        } catch (PlaywrightException timedOut) {
            return false;
        }
    }

    public String errorText() {
        return errorMessage.textContent();
    }
}
