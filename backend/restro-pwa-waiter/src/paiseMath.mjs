/**
 * Exact integer-paise billing and remainder-safe split arithmetic.
 * Zero floating-point drift on subtotals, GST, optional service charge, or bill splits.
 */

export function computeBillTotals({
  lines,
  gstEnabled = true,
  serviceChargeEnabled = false,
  serviceChargeBps = 0,
  voluntaryTipPaise = 0,
}) {
  const safeTip = Math.max(0, Math.trunc(Number(voluntaryTipPaise) || 0));
  let subtotalPaise = 0;
  let gstPaise = 0;

  for (const line of lines) {
    if (!line || line.status === 'CANCELLED') continue;
    const qty = Math.max(0, Math.trunc(Number(line.quantity) || 0));
    const unitPaise = Math.max(0, Math.trunc(Number(line.unit_price_paise ?? line.unitPricePaise) || 0));
    const gstBps = Math.max(0, Math.trunc(Number(line.gst_bps ?? line.gstBps ?? 500)));
    const lineSub = qty * unitPaise;
    subtotalPaise += lineSub;
    if (gstEnabled) {
      gstPaise += Math.round((lineSub * gstBps) / 10000);
    }
  }

  // Service charge is OFF by default and never taxed with GST.
  const scBps = serviceChargeEnabled ? Math.max(0, Math.trunc(Number(serviceChargeBps) || 0)) : 0;
  const serviceChargePaise = serviceChargeEnabled ? Math.round((subtotalPaise * scBps) / 10000) : 0;

  const totalBeforeTipPaise = subtotalPaise + gstPaise + serviceChargePaise;
  const totalWithTipPaise = totalBeforeTipPaise + safeTip;

  return {
    subtotalPaise,
    gstPaise,
    serviceChargePaise,
    voluntaryTipPaise: safeTip,
    totalBeforeTipPaise,
    totalWithTipPaise,
  };
}

export function allocateEvenSplit(totalPaise, partCount) {
  const safeTotal = Math.max(0, Math.trunc(Number(totalPaise) || 0));
  const count = Math.max(1, Math.min(12, Math.trunc(Number(partCount) || 1)));
  const base = Math.floor(safeTotal / count);
  const remainder = safeTotal % count;
  const parts = [];
  for (let i = 0; i < count; i += 1) {
    parts.push({
      label: `Guest ${i + 1}`,
      amountPaise: base + (i < remainder ? 1 : 0),
    });
  }
  return parts;
}

export function allocateBySeatSplit({
  lines,
  gstEnabled = true,
  serviceChargeEnabled = false,
  serviceChargeBps = 0,
}) {
  const bill = computeBillTotals({
    lines,
    gstEnabled,
    serviceChargeEnabled,
    serviceChargeBps,
    voluntaryTipPaise: 0,
  });
  const activeLines = lines.filter((l) => l && l.status !== 'CANCELLED');
  if (activeLines.length === 0) {
    return [{ label: 'Seat 1', amountPaise: bill.totalBeforeTipPaise }];
  }

  const bySeatSub = new Map();
  let totalSub = 0;
  for (const line of activeLines) {
    const seat = Math.max(1, Math.trunc(Number(line.seat_number ?? line.seatNumber) || 1));
    const sub = Math.max(0, Math.trunc(Number(line.quantity) || 0)) *
      Math.max(0, Math.trunc(Number(line.unit_price_paise ?? line.unitPricePaise) || 0));
    bySeatSub.set(seat, (bySeatSub.get(seat) || 0) + sub);
    totalSub += sub;
  }

  const sortedSeats = [...bySeatSub.keys()].sort((a, b) => a - b);
  if (totalSub === 0) {
    return sortedSeats.map((s) => ({ label: `Seat ${s}`, amountPaise: 0 }));
  }

  const parts = [];
  let allocated = 0;
  for (let i = 0; i < sortedSeats.length; i += 1) {
    const seat = sortedSeats[i];
    const seatSub = bySeatSub.get(seat) || 0;
    const isLast = i === sortedSeats.length - 1;
    const amountPaise = isLast
      ? bill.totalBeforeTipPaise - allocated
      : Math.round((bill.totalBeforeTipPaise * seatSub) / totalSub);
    allocated += amountPaise;
    parts.push({ label: `Seat ${seat}`, amountPaise });
  }
  return parts;
}
