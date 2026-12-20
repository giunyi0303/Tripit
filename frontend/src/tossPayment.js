const sdkUrl = 'https://js.tosspayments.com/v2/standard';
let sdkPromise;

function loadSdk() {
  if (window.TossPayments) return Promise.resolve(window.TossPayments);
  if (sdkPromise) return sdkPromise;

  sdkPromise = new Promise((resolve, reject) => {
    const script = document.createElement('script');
    script.src = sdkUrl;
    script.onload = () => {
      if (window.TossPayments) resolve(window.TossPayments);
      else reject(new Error('Payment SDK unavailable'));
    };
    script.onerror = () => {
      script.remove();
      reject(new Error('Payment SDK failed to load'));
    };
    document.head.append(script);
  }).catch(error => {
    sdkPromise = undefined;
    throw error;
  });
  return sdkPromise;
}

export async function openCardPayment(checkout, request) {
  const TossPayments = await loadSdk();
  const payment = TossPayments(checkout.clientKey).payment({ customerKey: TossPayments.ANONYMOUS });
  const successUrl = new URL(window.location.pathname, window.location.origin);
  successUrl.searchParams.set('paymentResult', 'success');
  successUrl.searchParams.set('requestId', request.id);
  const failUrl = new URL(successUrl);
  failUrl.searchParams.set('paymentResult', 'fail');

  await payment.requestPayment({
    method: 'CARD',
    amount: { currency: 'KRW', value: checkout.amount },
    orderId: checkout.orderId,
    orderName: Array.from(request.productTitle || 'TripIt 양도 상품').slice(0, 100).join(''),
    successUrl: successUrl.href,
    failUrl: failUrl.href,
  });
}
