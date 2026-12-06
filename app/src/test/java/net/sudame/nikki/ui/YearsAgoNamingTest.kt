package net.sudame.nikki.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class YearsAgoNamingTest {
  private class Job(
    val name: String,
  )

  @Test
  fun `同じ鍵では二重に始めない`() {
    val jobs = NamingJobs<String, Job>()
    assertTrue(jobs.start("12/6", Job("1")))
    assertFalse(jobs.start("12/6", Job("2")))
    assertTrue(jobs.start("12/5", Job("3")))
  }

  @Test
  fun `終わった仕事は帳簿から外れ、同じ鍵で始め直せる`() {
    val jobs = NamingJobs<String, Job>()
    val first = Job("1")
    jobs.start("12/6", first)
    assertTrue(jobs.finish("12/6", first))
    assertTrue(jobs.start("12/6", Job("2")))
  }

  @Test
  fun `日を移ると全部の仕事を返して帳簿を空にする`() {
    val jobs = NamingJobs<String, Job>()
    val a = Job("a")
    val b = Job("b")
    jobs.start("12/6", a)
    jobs.start("12/5", b)
    assertEquals(setOf(a, b), jobs.clear().toSet())
    assertTrue(jobs.start("12/6", Job("c")))
  }

  @Test
  fun `取り消した古い仕事が後から終わっても、戻ってきた日の新しい仕事と取り違えない`() {
    // A を開いて名前を引き始め、B へ移って取り消し、すぐ A へ戻って引き直す
    val jobs = NamingJobs<String, Job>()
    val old = Job("old")
    jobs.start("A", old)
    jobs.clear()
    val fresh = Job("fresh")
    jobs.start("A", fresh)
    // 古い仕事の後始末では、引き終えた印を付けず、新しい仕事も帳簿から外さない
    assertFalse(jobs.finish("A", old))
    assertFalse(jobs.start("A", Job("dup")))
    assertTrue(jobs.finish("A", fresh))
  }

  @Test
  fun `引いた結果は一定時間だけ覚え、見つからなかったことも覚える`() {
    var now = 0L
    val memo = TimedMemo<String, String>(5 * 60_000L) { now }
    assertNull(memo.get("駅"))
    memo.put("駅", "見本の駅")
    memo.put("公園", null)
    now = 5 * 60_000L - 1
    assertEquals(TimedMemo.Hit("見本の駅"), memo.get("駅"))
    assertEquals(TimedMemo.Hit<String>(null), memo.get("公園"))
    now = 5 * 60_000L
    assertNull(memo.get("駅"))
    assertNull(memo.get("公園"))
  }

  @Test
  fun `忘れると引き直す`() {
    val memo = TimedMemo<String, String>(60_000L) { 0L }
    memo.put("駅", "見本の駅")
    memo.clear()
    assertNull(memo.get("駅"))
  }
}
