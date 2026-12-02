package com.takeoff.tests;

import com.takeoff.base.AuthenticatedTest;
import com.takeoff.config.ConfigManager;
import com.takeoff.pages.BookingPage;
import com.takeoff.pages.HomePage;
import com.takeoff.pages.LoginPage;
import com.takeoff.pages.RefundPage;
import com.takeoff.pages.SearchPage;
import com.takeoff.pages.StaffPage;
import io.qameta.allure.Description;
import io.qameta.allure.Epic;
import io.qameta.allure.Feature;
import io.qameta.allure.Severity;
import io.qameta.allure.SeverityLevel;
import org.testng.Assert;
import org.testng.annotations.Test;

import java.time.LocalDate;

/**
 * Covers "My Users" ({@code /staff}, named after the backend route rather
 * than the sidebar label "My Users" like the rest of this suite) - where an
 * agent creates and manages sub-agent staff accounts (role, transaction
 * limit, login credentials), and what each {@link StaffPage.Role} actually
 * permits once that staff account signs in for itself.
 *
 * <p>None of Create, Edit or Reset Password move money directly -
 * Transaction Limit only caps what the staff member can spend per booking
 * against the main agent's balance, it doesn't move anything itself - so
 * this suite creates and modifies real staff accounts rather than stopping
 * short of submitting. The three CRUD tests each create their own staff
 * account so they stay independent of each other and of the pre-existing
 * "Sub Test" account.
 *
 * <p>Whether the Searching role is gated at the "Select" click on a search
 * result or only later when the form is submitted has changed between runs
 * of this suite (sidebar visibility may or may not differ by role depending
 * on the app's current build - not relied on here either way); both are
 * treated as valid confirmation of the role boundary (see
 * {@link #attemptBookingExpectingPermissionDenial}). Booking and Ticketing
 * genuinely require driving a real search/booking attempt under each, same
 * real-money category as {@code RefundTests}. {@code subUserRolePermissionsEscalateAcrossRoles}
 * confirms all three on a single staff account as its role is escalated
 * Searching -&gt; Booking -&gt; Ticketing (confirmed with the user - this
 * mirrors how an agent would actually promote one staff member over time,
 * rather than creating a fresh account per role): Searching can search, but
 * either can't proceed past selecting a fare or - if it does reach the
 * form - gets its booking attempt rejected with an explicit "Booking Failed
 * - ... You don't have permission for Booking" message and no reservation
 * is created; Booking can create a real Hold
 * booking (submits a real reservation and charges the agent's balance, same
 * as any other {@link com.takeoff.pages.BookingPage#confirmBooking()} call)
 * but Issue Ticket then shows an explicit "You don't have ticket issuing
 * permission" message and the booking stays on Hold rather than being paid
 * for in full; Ticketing can do both, and issuing charges the full remaining
 * fare on top. That test is therefore a real, un-refunded charge on every
 * run (one Hold for Booking, one Hold plus one full issuance for Ticketing)
 * - deliberately left out of {@code testng.xml}'s default suite, same as
 * {@code SignupTests}, so it only runs when invoked directly.
 */
@Epic("B2B OTA Portal")
@Feature("My Users")
public class StaffTests extends AuthenticatedTest {

    /** Slowed down from config.properties' default so the flow is easy to watch/verify visually. */
    @Override
    protected double slowMoMs() {
        return 500;
    }

    private static final String STAFF_PASSWORD = "TestPass123!";

    /** A staff account's two user-facing identifiers - {@link StaffPage} row lookups need the name, logins need the email. */
    private record StaffAccount(String name, String email) {
    }

    private String uniqueSuffix() {
        return String.valueOf(System.currentTimeMillis() % 10000000);
    }

    private String uniqueName(String suffix) {
        return "AutoTestStaff" + suffix;
    }

    private String uniqueEmail(String suffix) {
        return "autotest.staff." + suffix + "@example.com";
    }

    /** Matches the form's own placeholder format: 01XXXXXXXXX (11 digits, leading 0). */
    private String uniqueMobile(String suffix) {
        return "01" + String.format("%09d", Long.parseLong(suffix) % 1000000000L);
    }

    /** See {@link com.takeoff.tests.RefundTests} - traveller name fields reject digits. */
    private String uniqueAlphaSuffix() {
        long n = System.currentTimeMillis() % 456976; // 26^4
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 4; i++) {
            sb.append((char) ('A' + (int) (n % 26)));
            n /= 26;
        }
        return sb.toString();
    }

    /** Creates a fresh staff account with the Ticketing role and returns its unique name. */
    private String createStaffUser(StaffPage staffPage) {
        String suffix = uniqueSuffix();
        String name = uniqueName(suffix);

        staffPage.open();
        staffPage.openAddUserForm();
        staffPage.fillCreateForm(name, uniqueEmail(suffix), uniqueMobile(suffix),
                StaffPage.Role.TICKETING, STAFF_PASSWORD, 5000);
        staffPage.submitCreate();
        staffPage.closeConfirmationDialog();

        return name;
    }

    /**
     * Creates a fresh staff account under the given role with a transaction
     * limit well above the ~36,000 BDT fare the permission test books
     * against, so the limit itself never masks the role check being tested.
     * Password is always {@link #STAFF_PASSWORD}.
     */
    private StaffAccount createStaffUserWithRole(StaffPage staffPage, StaffPage.Role role) {
        String suffix = uniqueSuffix();
        String name = uniqueName(suffix);
        String email = uniqueEmail(suffix);

        staffPage.open();
        staffPage.openAddUserForm();
        staffPage.fillCreateForm(name, email, uniqueMobile(suffix), role, STAFF_PASSWORD, 50000);
        staffPage.submitCreate();
        staffPage.closeConfirmationDialog();

        return new StaffAccount(name, email);
    }

    /** Edits an existing staff account's role, as the main agent. Caller must already be signed in as the main agent. */
    private void changeStaffRole(StaffPage staffPage, String name, StaffPage.Role role) {
        staffPage.open();
        staffPage.openEditFormFor(name);
        staffPage.fillEditForm(role, 50000);
        staffPage.submitEdit();
        staffPage.closeConfirmationDialog();
    }

    private void loginAsMainAgent(StaffPage staffPage) {
        staffPage.logout();
        new LoginPage(page).login(ConfigManager.email(), ConfigManager.password());
        new HomePage(page).dismissPromoDialogIfPresent();
    }

    private void loginAsStaff(StaffPage staffPage, StaffAccount account) {
        staffPage.logout();
        new LoginPage(page).login(account.email(), STAFF_PASSWORD);
        new HomePage(page).dismissPromoDialogIfPresent();
    }

    /**
     * Searches, selects a fare, and drives the booking form through to a
     * real Hold booking (leaving {@code refundPage} positioned on
     * booking-view), returning its booking reference - everything the
     * Booking and Ticketing phases need before they diverge at Issue
     * Ticket. Retries with a different departure date if any step fails,
     * same as {@code RefundTests} - fare/seat availability for a specific
     * date isn't guaranteed.
     */
    private String searchSelectAndHoldBooking(RefundPage refundPage, String lastNamePrefix) {
        RuntimeException lastFailure = null;
        for (int dateOffsetDays = 0; dateOffsetDays <= 4; dateOffsetDays++) {
            try {
                return attemptSearchSelectAndHoldBooking(refundPage, lastNamePrefix, LocalDate.now().plusMonths(1).plusDays(dateOffsetDays));
            } catch (RuntimeException e) {
                lastFailure = e;
                System.out.println("Booking attempt failed (" + e.getClass().getSimpleName() + ": " + e.getMessage()
                        + ") - navigating back to Search and retrying with a different date.");
                page.navigate(ConfigManager.b2bUrl() + "search");
                new HomePage(page).dismissPromoDialogIfPresent();
            }
        }
        throw lastFailure;
    }

    private String attemptSearchSelectAndHoldBooking(RefundPage refundPage, String lastNamePrefix, LocalDate departureDate) {
        searchSelectFillAndConfirmBooking(lastNamePrefix, departureDate);
        refundPage.agreeAndConfirmReview();
        return refundPage.currentBookingReference();
    }

    /** Search, select a fare, fill traveler details, and click Confirm Booking - the part every role can reach regardless of permission. */
    private void searchSelectFillAndConfirmBooking(String lastNamePrefix, LocalDate departureDate) {
        String suffix = uniqueSuffix();
        String lastName = lastNamePrefix + uniqueAlphaSuffix();

        SearchPage searchPage = new SearchPage(page);
        searchPage.searchOneWayFlight("Dhaka", "DAC", "Dubai", "DXB", departureDate, "BS");
        Assert.assertTrue(searchPage.resultsCount() > 0, "Expected the signed-in role to be able to run a search");
        searchPage.selectResult(0);

        BookingPage bookingPage = new BookingPage(page);
        if (!bookingPage.isTravelerDetailsPageDisplayed()) {
            throw new IllegalStateException("Never reached the traveler-details form after selecting a fare");
        }
        bookingPage.fillRequiredTravelerDetails(
                "Mr", "RolePerm", lastName, LocalDate.of(1990, 5, 15),
                "RP" + suffix, LocalDate.now().minusYears(2), LocalDate.now().plusYears(3),
                "roleperm.autotest." + suffix + "@example.com", "171" + suffix);
        bookingPage.confirmBooking();
    }

    /**
     * Drives a full booking attempt - search, select, fill traveler
     * details, Confirm Booking, then the Review step - expecting the
     * Searching role to be blocked. Two different denial points have both
     * been observed live on this app (checked for in this order):
     * <ol>
     *   <li>Selecting a fare is a silent no-op - clicking "Select" fires no
     *   network request at all and never navigates past the results page
     *   (confirmed via a live diagnostic: zero requests, zero console
     *   output, zero dialogs over a 10s wait, vs. an immediate
     *   {@code POST /api/RePrice} + navigation to {@code /flights/form} for
     *   an unrestricted account). This is the current behavior.</li>
     *   <li>The form loads and Confirm Booking is reachable, but the Review
     *   step rejects it with an explicit "You don't have permission for
     *   Booking" message (the behavior this suite originally found -
     *   kept as a fallback in case the gate moves back).</li>
     * </ol>
     * Retries with a different date only on an unrelated failure (e.g.
     * search/seat flakiness) - either denial point above is the expected,
     * passing outcome, not something to retry away.
     */
    private void attemptBookingExpectingPermissionDenial(String lastNamePrefix) {
        RuntimeException lastUnexpectedFailure = null;
        for (int dateOffsetDays = 0; dateOffsetDays <= 4; dateOffsetDays++) {
            try {
                searchSelectFillAndConfirmBooking(lastNamePrefix, LocalDate.now().plusMonths(1).plusDays(dateOffsetDays));
                new RefundPage(page).agreeAndConfirmReview();
                Assert.fail("Expected the Searching role to be blocked from booking, but it reached a real Hold booking.");
            } catch (RuntimeException e) {
                // Catches both expected denials (permission message at Review, or a
                // silent no-op still parked on the results page) and any unrelated
                // Playwright-level flakiness during search/select.
                RefundPage refundPage = new RefundPage(page);
                boolean stillOnResultsPage = page.url().contains("/flights") && !page.url().contains("/flights/form");
                if (refundPage.isBookingPermissionDenied() || stillOnResultsPage) {
                    return;
                }
                lastUnexpectedFailure = e;
                System.out.println("Booking attempt failed for an unrelated reason (" + e.getClass().getSimpleName() + ": " + e.getMessage()
                        + ") - navigating back to Search and retrying with a different date.");
                page.navigate(ConfigManager.b2bUrl() + "search");
                new HomePage(page).dismissPromoDialogIfPresent();
            }
        }
        throw lastUnexpectedFailure;
    }

    @Test
    @Severity(SeverityLevel.CRITICAL)
    @Description("An agent can create a new sub-agent staff account with a role, transaction limit, and login credentials.")
    public void agentCanCreateANewStaffUser() {
        StaffPage staffPage = new StaffPage(this.page);
        String name = createStaffUser(staffPage);

        Assert.assertEquals(staffPage.rowCountFor(name), 1, "Expected exactly one row for the newly created staff account");
        String row = staffPage.roleFor(name);
        Assert.assertTrue(row.contains("Ticketing"), "Expected the new staff account to have the Ticketing role");
        Assert.assertTrue(row.contains("Active"), "Expected a newly created staff account to default to Active");
    }

    @Test
    @Severity(SeverityLevel.NORMAL)
    @Description("An agent can edit a staff account's role and transaction limit.")
    public void agentCanEditAStaffUsersRoleAndLimit() {
        StaffPage staffPage = new StaffPage(this.page);
        String name = createStaffUser(staffPage);

        staffPage.openEditFormFor(name);
        staffPage.fillEditForm(StaffPage.Role.BOOKING, 7500);
        staffPage.submitEdit();
        staffPage.closeConfirmationDialog();

        String row = staffPage.roleFor(name);
        Assert.assertTrue(row.contains("Booking"), "Expected the staff account's role to update to Booking");
        Assert.assertTrue(row.contains("7,500") || row.contains("7500"), "Expected the staff account's transaction limit to update to 7,500");
    }

    @Test
    @Severity(SeverityLevel.NORMAL)
    @Description("An agent can reset a staff account's password.")
    public void agentCanResetAStaffUsersPassword() {
        StaffPage staffPage = new StaffPage(this.page);
        String name = createStaffUser(staffPage);

        staffPage.openResetFormFor(name);
        staffPage.fillResetForm("NewTestPass456!");
        staffPage.submitReset();
        staffPage.closeConfirmationDialog();

        Assert.assertEquals(staffPage.rowCountFor(name), 1, "Expected the staff account to still be present after resetting its password");
    }

    /**
     * Escalates one staff account's role Searching -&gt; Booking -&gt;
     * Ticketing and verifies each boundary for real - see the class
     * javadoc. The Booking and Ticketing phases both create a real Hold
     * booking (one charge each) and Ticketing issues a real ticket on top
     * (a second charge) - left out of {@code testng.xml}'s default suite;
     * run it with
     * {@code -Dtest=StaffTests#subUserRolePermissionsEscalateAcrossRoles}.
     */
    @Test
    @Severity(SeverityLevel.CRITICAL)
    @Description("A single staff account's permissions are verified as its role is escalated Searching -> Booking -> Ticketing: Searching can search but not proceed to booking, Booking can hold but not issue, Ticketing can issue for real.")
    public void subUserRolePermissionsEscalateAcrossRoles() {
        StaffPage staffPage = new StaffPage(this.page);
        StaffAccount account = createStaffUserWithRole(staffPage, StaffPage.Role.SEARCHING);

        // --- Searching: can search and fill out a full booking, but the final confirm is rejected ---
        loginAsStaff(staffPage, account);
        attemptBookingExpectingPermissionDenial("SearchingRole");

        // --- Promote to Booking: can hold a real booking, but Issue Ticket is blocked ---
        loginAsMainAgent(staffPage);
        changeStaffRole(staffPage, account.name(), StaffPage.Role.BOOKING);

        loginAsStaff(staffPage, account);
        RefundPage refundPage = new RefundPage(page);
        searchSelectAndHoldBooking(refundPage, "BookingRole");

        refundPage.agreeAndIssueTicket();
        Assert.assertTrue(refundPage.isTicketIssuingPermissionDenied(),
                "Expected the Booking role to be blocked from issuing with an explicit permission message");
        Assert.assertFalse(refundPage.hasProgressedPastHold(),
                "Expected the booking to remain on Hold - no money should have moved for the Booking role");

        // --- Promote to Ticketing: can issue for real ---
        loginAsMainAgent(staffPage);
        changeStaffRole(staffPage, account.name(), StaffPage.Role.TICKETING);

        loginAsStaff(staffPage, account);
        String reference = searchSelectAndHoldBooking(refundPage, "TicketingRole");

        refundPage.agreeAndIssueTicket();
        Assert.assertFalse(refundPage.isTicketIssuingPermissionDenied(),
                "Expected the Ticketing role to be allowed to issue, with no permission message");
        Assert.assertTrue(refundPage.waitUntilProgressedPastHold(reference),
                "Expected the booking to move past Hold once issued under the Ticketing role");
    }
}
