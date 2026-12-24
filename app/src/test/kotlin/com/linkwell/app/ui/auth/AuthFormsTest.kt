package com.linkwell.app.ui.auth

import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialUnknownException
import androidx.credentials.exceptions.NoCredentialException
import com.linkwell.core.account.DifferentAccountException
import com.linkwell.core.account.Identity
import com.linkwell.core.hub.HubException
import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AuthFormsTest {
  private val usual = "https://usual.example"
  private val token = "hubi_0123456789abcdef.Ab-c_D"

  @Test fun readsTheSignUpLinkAndItsServer() {
    fun check(text: String, server: String) = readSignUpLink(text, usual).let { assertEquals(server, it?.server); assertEquals(token, it?.token) }
    check("https://hub.example/signup#$token", "https://hub.example")
    check("http://127.0.0.1:3000/signup/#$token", "http://127.0.0.1:3000")
    check("https://hub.example/base/signup#$token", "https://hub.example/base")
    check("hub.example/signup#$token", "hub.example")
    check("Hi! Join here: https://hub.example/signup#$token. See you", "https://hub.example")
    check("  $token ", usual)
  }

  @Test fun refusesOtherTexts() {
    for (t in listOf("", "hello", "https://hub.example/signup", "https://hub.example/join#abc", "linkwell://join?v=1&t=abc")) assertNull(t, readSignUpLink(t, usual))
    assertTrue(signUpLinkProblem("linkwell://join?v=1&t=abc").contains("for a chat"))
    assertFalse(signUpLinkProblem("hello").contains("for a chat"))
    assertTrue(signUpLinkProblem(" ").startsWith("Paste"))
  }

  @Test fun anOpenedLinkGoesStraightToNameAndPassword() {
    val form = SignUpForm()
    form.typeLink("hello"); form.next(); assertEquals(1, form.step)
    form.open("https://hub.example/signup#$token")
    assertEquals(2, form.step); assertEquals("hub.example", form.otherServer); assertNull(form.problems.link)
  }

  @Test fun checksNameAndPasswordFirst() {
    assertEquals(SignUpProblems(), checkSignUp("priya.s", "a long sentence"))
    assertNotNull(checkSignUp("pr", "a long sentence").username)
    assertNotNull(checkSignUp("-priya", "a long sentence").username)
    assertNotNull(checkSignUp("priya", "short").password)
  }

  @Test fun signUpErrorsGoToTheirField() {
    fun said(m: String) = signUpProblems(HubException.BadRequest(m))
    assertNotNull(said("Username is already taken.").username)
    assertNotNull(said("This invitation is not valid. Ask for a new one.").link)
    assertEquals(USERNAME_RULE, said("Username must be 3 to 32 characters").username)
    assertEquals(PASSWORD_RULE, said("Password must be 12 to 128 characters.").password)
    assertNotNull(said("RAW").page)
    assertFalse(said("RAW").page!!.contains("RAW"))
    assertNotNull(signUpProblems(HubException.Network(IOException("username"))).page)
  }

  @Test fun serverAddresses() {
    assertTrue(looksLikeServer("https://hub.example")); assertTrue(looksLikeServer("hub.example:3000"))
    assertFalse(looksLikeServer("")); assertFalse(looksLikeServer("my server")); assertFalse(looksLikeServer("ftp://hub.example"))
  }

  private val me = Identity(usual, "d", "LinkWell · Pixel", "t", "priya", null)

  @Test fun passwordForTheKnownAccount() {
    val form = PasswordForm(me)
    assertFalse(form.askName); assertFalse(form.starting()); assertEquals(NO_PASSWORD, form.problem); assertNull(form.nameProblem)
    form.typePassword("x")
    assertTrue(form.starting()); assertNull(form.otherName)
    form.failed(HubException.Unauthorized("RAW"))
    // Refused: the stored name could be wrong too, so it can be changed now; what was typed stays.
    assertEquals(WRONG_PASSWORD, form.problem); assertTrue(form.askName); assertEquals("x", form.password); assertNull(form.otherName)
    form.typeName("priya2")
    assertEquals("priya2", form.otherName); assertNull(form.problem)
  }

  @Test fun phoneFromAWebLinkAsksForTheName() {
    val form = PasswordForm(me.copy(username = me.deviceName))
    form.typePassword("x")
    assertTrue(form.askName); assertFalse(form.starting()); assertEquals(NO_USERNAME, form.nameProblem)
    form.typeName("priya")
    assertNull(form.nameProblem); assertTrue(form.starting()); assertEquals("priya", form.otherName)
  }

  @Test fun anotherAccountIsToldWhoseChatsTheseAre() {
    assertTrue(passwordProblem(DifferentAccountException(), "priya").endsWith("belong to priya."))
    assertTrue(passwordProblem(DifferentAccountException(), null).contains("another one"))
  }

  @Test fun emptyFieldsAreMarkedOneByOne() {
    val form = SignInForm()
    assertFalse(form.complete()); assertEquals(NO_USERNAME, form.nameProblem); assertEquals(NO_PASSWORD, form.problem)
    form.typeUsername("priya")
    assertNull(form.nameProblem)
    assertFalse(form.complete()); assertNull(form.nameProblem)
    form.typePassword("x")
    assertTrue(form.complete())
    assertNotNull(checkSignUp("", "").username); assertNotNull(checkSignUp("", "").password)
  }

  @Test fun onlyAGoogleAccountIsAskedForGoogle() {
    val way = GoogleWay("x.apps", signUp = true)
    val me = Identity("https://usual.example", "d1", "Phone", "t", "priya", null, "hubs_x")
    assertEquals(Proof.PASSWORD, proofFor(me, way))
    assertEquals(Proof.GOOGLE, proofFor(me.copy(viaGoogle = true), way))
    assertEquals(Proof.PASSWORD, proofFor(me.copy(viaGoogle = true), null))
    assertEquals(Proof.EITHER, proofFor(me.copy(appToken = null), way))
    assertEquals(Proof.EITHER, proofFor(null, way))
    val form = PasswordForm(me)
    assertFalse(form.showsPassword(Proof.GOOGLE)); form.usePassword(); assertTrue(form.showsPassword(Proof.GOOGLE))
  }

  @Test fun closingGooglesDialogIsNoProblemButItsOwnFailuresAre() {
    assertNull(dialogProblem(GetCredentialCancellationException("activity is cancelled by the user.")))
    assertNull(dialogProblem(GetCredentialCancellationException(null)))
    assertNull(dialogProblem(GetCredentialCancellationException("[16] Cancelled by user."))) // as seen on a phone, 2026-12-25
    assertEquals(GOOGLE_FAILED, dialogProblem(GetCredentialCancellationException("[16] Account reauth failed.")))
    assertEquals(GOOGLE_NO_ACCOUNT, dialogProblem(NoCredentialException("none")))
    assertEquals(GOOGLE_FAILED, dialogProblem(GetCredentialUnknownException("raw")))
  }

  @Test fun googleErrorsSpeakPlainly() {
    assertTrue("isn't taking new people" in googleProblem(HubException.Forbidden("RAW")))
    assertTrue("can't reach Google" in googleProblem(HubException.Server(503, "RAW")))
    assertFalse("RAW" in googleProblem(HubException.Unauthorized("RAW")))
    assertTrue("belong to priya" in googleAgainProblem(DifferentAccountException(), "priya"))
  }

  @Test fun theUsernamePageKnowsATakenNameFromALateTicket() {
    val form = GoogleNameForm(" Priya S")
    assertEquals("priyas", form.username)
    form.failed(HubException.BadRequest("Username is already taken."))
    assertNotNull(form.problem); assertFalse(form.expired)
    form.type("priya2"); assertNull(form.problem)
    form.failed(HubException.BadRequest("This Google sign-up has expired. Please start again."))
    assertTrue(form.expired); assertNotNull(form.pageProblem)
  }
}
