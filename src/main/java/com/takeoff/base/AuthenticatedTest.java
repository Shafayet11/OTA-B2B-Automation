package com.takeoff.base;

import com.takeoff.config.ConfigManager;
import com.takeoff.pages.HomePage;
import com.takeoff.pages.LoginPage;
import org.testng.annotations.BeforeMethod;

/** Base for tests that need to start already logged in (Search, Booking, ...). */
public abstract class AuthenticatedTest extends BaseTest {

    @BeforeMethod(dependsOnMethods = "setUp")
    public void logIn() {
        // A full-screen "Announcement" dialog can cover a fresh homepage load
        // before any login attempt - it intercepts clicks on the login button
        // and can race fill() on the form fields too (confirmed by
        // exploration: either shows up as the click never registering, or as
        // a false "Email/Password is required" once an input's value didn't
        // actually stick). Must be dismissed before interacting with the form.
        new HomePage(page).dismissPromoDialogIfPresent();
        new LoginPage(page).login(ConfigManager.email(), ConfigManager.password());
        // The promo dialog can re-appear on the post-login page too.
        new HomePage(page).dismissPromoDialogIfPresent();
    }
}
