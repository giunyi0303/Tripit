export function discountPercent(originalPrice, price) {
  if (!Number.isInteger(originalPrice) || !Number.isInteger(price) || price < 1 || originalPrice <= price) {
    return null;
  }
  return Math.round((originalPrice - price) * 100 / originalPrice);
}
