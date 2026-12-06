export function clearCouponSelection({ couponRef, couponIdRef, main, previousPage }) {
  couponRef.value = {}
  couponIdRef.value = 0
  main.DEL_COUPON()
  if (previousPage && typeof previousPage === 'object') {
    previousPage.coupon = {}
  }
}
