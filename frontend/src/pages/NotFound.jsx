import { Link } from "react-router-dom";
import { Container } from "../components/Layout";
import { Button } from "../components/ui";

export default function NotFound() {
  return (
    <Container className="py-32 text-center">
      <div className="font-display text-[8rem] font-bold leading-none text-brass">404</div>
      <h1 className="text-3xl font-semibold mt-4">No lot here</h1>
      <p className="text-mist mt-2">This page was withdrawn from sale, or never listed.</p>
      <Link to="/explore" className="inline-block mt-8"><Button size="lg">Browse live lots</Button></Link>
    </Container>
  );
}
